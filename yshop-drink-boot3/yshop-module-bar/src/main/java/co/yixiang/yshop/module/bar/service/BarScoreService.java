package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.module.bar.dal.dataobject.*;
import co.yixiang.yshop.module.bar.dal.mysql.*;
import co.yixiang.yshop.module.bar.enums.BarAssetType;
import co.yixiang.yshop.module.bar.service.engine.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;

@Service
@RequiredArgsConstructor
public class BarScoreService {
    private final BarTournamentMapper tournamentMapper;
    private final BarScoreRuleMapper ruleMapper;
    private final BarScoreFlowMapper scoreFlowMapper;
    private final BarRankScoreMapper rankScoreMapper;
    private final BarMemberDayStatMapper dayStatMapper;
    private final BarSeasonMapper seasonMapper;
    private final BarSeasonService seasonService;
    private final BarAssetService assetService;
    private final ObjectMapper objectMapper;
    private final BarShopService shops;
    private final BarTicketItemMapper ticketMapper;
    private final BarDayCloseMapper dayCloseMapper;

    public record SettleItem(@NotNull @Positive Long userId, @Min(0) @Max(1) int seatCount,
                             @Min(0) @Max(1000) int rebuyCount, @Min(1) @Max(3) Integer rank) {}
    public record SettleResult(int users, long totalPoints) {}

    @SneakyThrows
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public Long createTournament(Long shopId, String formatCode, String name, LocalDateTime startTime) {
        shops.lockShop(shopId);
        if (name == null || name.isBlank() || name.length() > 100 || formatCode == null || formatCode.isBlank()) throw exception(INVALID_ARGUMENT);
        BarSeasonDO season = seasonService.seasonAt(shopId, startTime);
        requireUninherited(shopId,season.getId());
        assertNoLaterSettlement(shopId, season.getId(), startTime, Long.MAX_VALUE);
        BarScoreRuleDO rule = findRule(shopId, season.getId(), formatCode);
        if (rule == null) throw exception(RULE_NOT_FOUND);
        BarScoreEngine.RuleSnap snap = new BarScoreEngine.RuleSnap(rule.getFormatCode(),
                rule.getSeatPoint(), rule.getRebuyPoint(), rule.getFirstPoint(), rule.getSecondPoint(), rule.getThirdPoint(), rule.getFirstWinPoint());
        BarTournamentDO t = new BarTournamentDO();
        t.setShopId(shopId); t.setSeasonId(season.getId()); t.setFormatCode(formatCode);
        t.setName(name); t.setStartTime(startTime); t.setStatus(1);
        t.setRuleSnapshot(objectMapper.writeValueAsString(snap)); tournamentMapper.insert(t);
        return t.getId();
    }

    public BarTournamentDO getTournament(Long id) {
        BarTournamentDO t = tournamentMapper.selectById(id);
        if (t == null) throw exception(TOURNAMENT_NOT_FOUND);
        return t;
    }

    public PageResult<BarTournamentDO> tournaments(Long shopId, Integer status, PageParam params) {
        shops.requireShop(shopId);
        var page = tournamentMapper.selectPage(new Page<>(params.getPageNo(),params.getPageSize()),
                new LambdaQueryWrapper<BarTournamentDO>().eq(BarTournamentDO::getShopId,shopId)
                    .eq(status != null,BarTournamentDO::getStatus,status).orderByDesc(BarTournamentDO::getStartTime,BarTournamentDO::getId));
        return new PageResult<>(page.getRecords(),page.getTotal());
    }

    @SneakyThrows
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public SettleResult settle(Long tournamentId, List<SettleItem> items) {
        // Discover shop before locking, then reload by a locking read (no stale RR snapshot).
        BarTournamentDO discovered = getTournament(tournamentId);
        shops.lockShop(discovered.getShopId());
        BarTournamentDO t = tournamentMapper.selectList(new LambdaQueryWrapper<BarTournamentDO>()
                .eq(BarTournamentDO::getId,tournamentId).last("FOR UPDATE")).stream().findFirst().orElseThrow(()->exception(TOURNAMENT_NOT_FOUND));
        if (t.getStatus() >= 2) throw exception(TOURNAMENT_STATUS_INVALID);
        if (t.getStartTime().isAfter(co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now())) throw exception(INVALID_ARGUMENT);
        BarSeasonDO season = seasonService.getSeason(t.getShopId(),t.getSeasonId());
        requireUninherited(t.getShopId(),t.getSeasonId());
        if (items == null || items.isEmpty()) throw exception(TOURNAMENT_SETTLE_EMPTY);
        if (items.size() > 100) throw exception(INVALID_ARGUMENT);
        Set<Long> users = new HashSet<>(); Set<Integer> ranks = new HashSet<>();
        for (SettleItem item : items) {
            if (item == null || item.userId() == null || item.seatCount() != 1 || item.rebuyCount() < 0 || item.rebuyCount() > 1000
                    || !users.add(item.userId()) || (item.rank() != null && (item.rank() < 1 || item.rank() > 3 || !ranks.add(item.rank())))) throw exception(INVALID_ARGUMENT);
            shops.requireMember(item.userId());
        }
        assertNoLaterSettlement(t.getShopId(),t.getSeasonId(),t.getStartTime(),t.getId());
        long earlierPending = tournamentMapper.selectCount(new LambdaQueryWrapper<BarTournamentDO>()
                .eq(BarTournamentDO::getShopId,t.getShopId()).eq(BarTournamentDO::getSeasonId,t.getSeasonId())
                .lt(BarTournamentDO::getStatus,2).and(w->w.lt(BarTournamentDO::getStartTime,t.getStartTime())
                    .or(o->o.eq(BarTournamentDO::getStartTime,t.getStartTime()).lt(BarTournamentDO::getId,t.getId()))));
        if (earlierPending > 0) throw exception(OUT_OF_ORDER);
        LocalDate date = BarBusinessDay.bizDateOf(t.getStartTime());
        requirePriorDaysClosed(t.getShopId(),season,date);
        // A completed absence day cannot later accept a score-changing match.
        if (scoreFlowMapper.selectCount(new LambdaQueryWrapper<BarScoreFlowDO>()
                .eq(BarScoreFlowDO::getShopId,t.getShopId()).eq(BarScoreFlowDO::getSeasonId,t.getSeasonId())
                .eq(BarScoreFlowDO::getBizType,"PENALTY").eq(BarScoreFlowDO::getBizDate,date)) > 0) throw exception(OUT_OF_ORDER);
        BarScoreEngine.RuleSnap snap = objectMapper.readValue(t.getRuleSnapshot(),BarScoreEngine.RuleSnap.class);
        long total = 0;
        for (SettleItem item : items) {
            var part = BarScoreEngine.settle(snap,new BarScoreEngine.UserResult(item.userId(),item.seatCount(),item.rebuyCount(),item.rank()));
            BarMemberDayStatDO stat = stat(t.getShopId(),item.userId(),date);
            boolean firstPlay = stat == null || stat.getPlayedCount() == 0;
            boolean firstWin = part.top3() && (stat == null || stat.getFirstWin() == 0);
            if (stat == null) {
                stat = new BarMemberDayStatDO(); stat.setShopId(t.getShopId());stat.setUserId(item.userId());stat.setBizDate(date);
                stat.setPlayedCount(0);stat.setTop3Count(0);stat.setFirstWin(0);stat.setFirstWinFormat("");
            }
            stat.setPlayedCount(stat.getPlayedCount()+1);
            stat.setTop3Count(stat.getTop3Count()+(part.top3()?1:0));
            if(firstWin){stat.setFirstWin(1);stat.setFirstWinFormat(snap.formatCode());}
            if(stat.getId()==null) dayStatMapper.insert(stat); else dayStatMapper.updateById(stat);
            int playStreak = playStreak(t.getShopId(),item.userId(),date,season);
            int topStreak = part.top3() ? Math.min(6,1+previousTop3(t.getShopId(),item.userId(),season.getId(),date)) : 0;
            int extra = (firstWin?snap.firstWinPoint():0)+(firstPlay?BarTaskEngine.playReward(playStreak):0)
                    +(part.top3()?BarTaskEngine.top3Reward(topStreak):0);
            BarRankScoreDO rs = seasonService.ensureRankScore(t.getShopId(),item.userId(),t.getSeasonId());
            int oldThreshold = rs.getTierThreshold();
            int before = rs.getScore(); rs = seasonService.addScore(rs,part.total());
            insertFlow(t.getShopId(),item.userId(),t.getSeasonId(),part.total(),rs.getScore()-before,rs.getScore(),"SETTLE",t.getId(),date,
                    "赛事:"+t.getName()+" 上桌"+part.seatPoints()+" Rebuy"+part.rebuyPoints()+" 名次"+part.rankPoints());
            total += rs.getScore()-before;
            if(extra != 0){
                before = rs.getScore();rs = seasonService.addScore(rs,extra);
                insertFlow(t.getShopId(),item.userId(),t.getSeasonId(),extra,rs.getScore()-before,rs.getScore(),"TASK",t.getId(),date,
                        "首胜"+(firstWin?snap.firstWinPoint():0)+" 连续参赛"+playStreak+"天 连续前三"+topStreak+"场");
                total += rs.getScore()-before;
            }
            applyTierCrossing(t.getShopId(),t.getSeasonId(),item.userId(),t.getId(),oldThreshold);
        }
        t.setStatus(2);t.setResultJson(objectMapper.writeValueAsString(items));tournamentMapper.updateById(t);
        return new SettleResult(items.size(),total);
    }

    private void assertNoLaterSettlement(Long shopId,Long seasonId,LocalDateTime time,Long id) {
        if(dayCloseMapper.closedFrom(shopId,seasonId,BarBusinessDay.bizDateOf(time))>0)throw exception(OUT_OF_ORDER);
        if(scoreFlowMapper.selectCount(new LambdaQueryWrapper<BarScoreFlowDO>().eq(BarScoreFlowDO::getShopId,shopId)
                .eq(BarScoreFlowDO::getSeasonId,seasonId).eq(BarScoreFlowDO::getBizType,"PENALTY")
                .ge(BarScoreFlowDO::getBizDate,BarBusinessDay.bizDateOf(time)))>0)throw exception(OUT_OF_ORDER);
        if (tournamentMapper.selectCount(new LambdaQueryWrapper<BarTournamentDO>()
                .eq(BarTournamentDO::getShopId,shopId).eq(BarTournamentDO::getSeasonId,seasonId).eq(BarTournamentDO::getStatus,2)
                .and(w->w.gt(BarTournamentDO::getStartTime,time).or(o->o.eq(BarTournamentDO::getStartTime,time).gt(BarTournamentDO::getId,id)))) > 0) throw exception(OUT_OF_ORDER);
    }

    private BarMemberDayStatDO stat(Long shopId,Long userId,LocalDate date){
        return dayStatMapper.selectOne(new LambdaQueryWrapper<BarMemberDayStatDO>()
                .eq(BarMemberDayStatDO::getShopId,shopId).eq(BarMemberDayStatDO::getUserId,userId).eq(BarMemberDayStatDO::getBizDate,date));
    }

    private int playStreak(Long shopId,Long userId,LocalDate date,BarSeasonDO season){
        LocalDate floor = BarBusinessDay.bizDateOf(season.getStartTime());
        List<BarMemberDayStatDO> rows = dayStatMapper.selectList(new LambdaQueryWrapper<BarMemberDayStatDO>()
                .eq(BarMemberDayStatDO::getShopId,shopId).eq(BarMemberDayStatDO::getUserId,userId)
                .between(BarMemberDayStatDO::getBizDate,date.minusDays(59).isBefore(floor)?floor:date.minusDays(59),date)
                .orderByDesc(BarMemberDayStatDO::getBizDate));
        int streak=0;LocalDate expected=date;
        for(var row:rows){ if(!row.getBizDate().equals(expected)||row.getPlayedCount()==0)break; streak++;expected=expected.minusDays(1); }
        return streak;
    }

    @SneakyThrows
    private int previousTop3(Long shopId,Long userId,Long seasonId,LocalDate date){
        // Only six preceding successful results are needed: progress and reward cap at six games.
        List<BarScoreFlowDO> prior = scoreFlowMapper.selectList(new LambdaQueryWrapper<BarScoreFlowDO>()
                .eq(BarScoreFlowDO::getShopId,shopId).eq(BarScoreFlowDO::getUserId,userId).eq(BarScoreFlowDO::getSeasonId,seasonId)
                .eq(BarScoreFlowDO::getBizType,"SETTLE").eq(BarScoreFlowDO::getBizDate,date).orderByDesc(BarScoreFlowDO::getId).last("LIMIT 6"));
        int streak=0;
        for(var flow:prior){
            var priorTournament=getTournament(flow.getBizId());
            List<SettleItem> results=objectMapper.readValue(priorTournament.getResultJson(),new TypeReference<>(){});
            var result=results.stream().filter(r->r.userId().equals(userId)).findFirst().orElseThrow(()->exception(INVALID_ARGUMENT));
            if(result.rank()==null||result.rank()<1||result.rank()>3)break;streak++;
        }
        return streak;
    }

    private void applyTierCrossing(Long shopId,Long seasonId,Long userId,Long bizId,int prevThreshold){
        var ladder=seasonService.ladder(seasonId);var rs=seasonService.ensureRankScore(shopId,userId,seasonId);
        for(var tier:ladder){
            if(tier.getThreshold()>prevThreshold&&tier.getThreshold()<=rs.getScore()&&tier.getGiftJson()!=null&&!tier.getGiftJson().isBlank()) grantGift(shopId,userId,tier,bizId);
        }
        var tier=seasonService.tierOf(ladder,rs.getScore());
        if(tier.getThreshold()>prevThreshold)rankScoreMapper.update(null,new LambdaUpdateWrapper<BarRankScoreDO>()
                .set(BarRankScoreDO::getTierName,tier.getName()).set(BarRankScoreDO::getTierThreshold,tier.getThreshold()).eq(BarRankScoreDO::getId,rs.getId()));
    }

    @SneakyThrows
    private void grantGift(Long shopId,Long userId,BarTierConfigDO tier,Long bizId){
        Map<String,Long> gifts=objectMapper.readValue(tier.getGiftJson(),new TypeReference<>(){});
        for(var gift:gifts.entrySet()){
            BarAssetType type=BarAssetType.valueOf(gift.getKey());
            // gift_json is in internal units: 30 tenths = three cards.
            assetService.change(shopId,userId,type,type==BarAssetType.TICKET?ticketId(shopId):0L,gift.getValue(),"GRANT",bizId,"段位礼包:"+tier.getName());
        }
    }
    private long ticketId(Long shopId){
        var definitions=ticketMapper.selectList(new LambdaQueryWrapper<BarTicketItemDO>()
                .eq(BarTicketItemDO::getShopId,shopId).eq(BarTicketItemDO::getStatus,0).eq(BarTicketItemDO::getDenomFen,8800));
        if(definitions.size()!=1)throw exception(TICKET_NOT_FOUND);
        return definitions.get(0).getId();
    }

    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public int adjustScore(Long shopId,Long userId,Long seasonId,int delta,String reason){
        shops.lockShop(shopId);shops.requireMember(userId);
        var season=seasonId==null?seasonService.currentSeason(shopId):seasonService.getSeason(shopId,seasonId);
        if(season.getStartTime().isAfter(co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now()))throw exception(INVALID_ARGUMENT);
        requireUninherited(shopId,season.getId());
        LocalDate adjustmentDate=BarBusinessDay.bizDateOf(co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now());
        LocalDate lastSeasonDay=season.getEndTime().toLocalDate().minusDays(1);
        if(adjustmentDate.isAfter(lastSeasonDay))adjustmentDate=lastSeasonDay;
        requirePriorDaysClosed(shopId,season,adjustmentDate);
        if(dayCloseMapper.closedSeason(shopId,adjustmentDate)!=null)throw exception(OUT_OF_ORDER);
        var rs=seasonService.ensureRankScore(shopId,userId,season.getId());int threshold=rs.getTierThreshold(),before=rs.getScore();
        rs=seasonService.addScore(rs,delta);
        insertFlow(shopId,userId,season.getId(),delta,rs.getScore()-before,rs.getScore(),"ADJUST",null,adjustmentDate,reason==null?"人工调整":reason);
        applyTierCrossing(shopId,season.getId(),userId,null,threshold);return rs.getScore();
    }

    private void requirePriorDaysClosed(Long shopId,BarSeasonDO season,LocalDate date){
        LocalDate start=season.getStartTime().toLocalDate();
        long days=java.time.temporal.ChronoUnit.DAYS.between(start,date);
        if(days<0 || dayCloseMapper.countClosed(shopId,season.getId(),start,date)!=days)throw exception(OUT_OF_ORDER);
    }

    private void requireUninherited(Long shopId,Long seasonId){
        var current=seasonService.getSeason(shopId,seasonId);
        if(seasonMapper.selectCount(new LambdaQueryWrapper<BarSeasonDO>().eq(BarSeasonDO::getShopId,shopId)
                .gt(BarSeasonDO::getInheritRatio,0).ge(BarSeasonDO::getStartTime,current.getEndTime()))>0)throw exception(OUT_OF_ORDER);
        if(scoreFlowMapper.selectCount(new LambdaQueryWrapper<BarScoreFlowDO>().eq(BarScoreFlowDO::getShopId,shopId)
                .eq(BarScoreFlowDO::getBizType,"INHERIT").eq(BarScoreFlowDO::getBizId,seasonId))>0)throw exception(OUT_OF_ORDER);
    }

    private void insertFlow(Long shopId,Long userId,Long seasonId,int requested,int applied,int after,String type,Long bizId,LocalDate date,String reason){
        var flow=new BarScoreFlowDO();flow.setShopId(shopId);flow.setUserId(userId);flow.setSeasonId(seasonId);flow.setDelta(applied);
        flow.setRequestedDelta(requested);flow.setAfterScore(after);flow.setBizType(type);flow.setBizId(bizId);flow.setBizDate(date);flow.setReason(reason);scoreFlowMapper.insert(flow);
    }

    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public void voidTournament(Long id){
        var discovered=getTournament(id);shops.lockShop(discovered.getShopId());
        var t=tournamentMapper.selectList(new LambdaQueryWrapper<BarTournamentDO>().eq(BarTournamentDO::getId,id).last("FOR UPDATE")).get(0);
        if(t.getStatus()>=2)throw exception(TOURNAMENT_STATUS_INVALID);t.setStatus(3);tournamentMapper.updateById(t);
    }

    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public int dailyAbsentSettle(Long shopId,LocalDate date){
        shops.lockShop(shopId);
        if(date==null||!date.isBefore(BarBusinessDay.bizDateOf(co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now())))throw exception(INVALID_ARGUMENT);
        var season=seasonService.seasonAt(shopId,BarBusinessDay.seasonDayStartOf(date));
        if(dayCloseMapper.closedSeason(shopId,date)!=null)return 0;
        long precedingDays=java.time.temporal.ChronoUnit.DAYS.between(season.getStartTime().toLocalDate(),date);
        if(dayCloseMapper.countClosed(shopId,season.getId(),season.getStartTime().toLocalDate(),date)!=precedingDays)throw exception(OUT_OF_ORDER);
        if(dayCloseMapper.closedFrom(shopId,season.getId(),date.plusDays(1))>0)throw exception(OUT_OF_ORDER);
        if(tournamentMapper.selectCount(new LambdaQueryWrapper<BarTournamentDO>().eq(BarTournamentDO::getShopId,shopId)
                .eq(BarTournamentDO::getSeasonId,season.getId()).lt(BarTournamentDO::getStatus,2)
                .lt(BarTournamentDO::getStartTime,BarBusinessDay.bizStartOf(date.plusDays(1))))>0)throw exception(OUT_OF_ORDER);
        var scores=rankScoreMapper.selectList(new LambdaQueryWrapper<BarRankScoreDO>().eq(BarRankScoreDO::getShopId,shopId).eq(BarRankScoreDO::getSeasonId,season.getId()));
        int n=0;
        for(var row:scores){
            var today=stat(shopId,row.getUserId(),date);if(today!=null&&today.getPlayedCount()>0)continue;
            if(scoreFlowMapper.selectCount(new LambdaQueryWrapper<BarScoreFlowDO>().eq(BarScoreFlowDO::getShopId,shopId)
                    .eq(BarScoreFlowDO::getSeasonId,season.getId()).eq(BarScoreFlowDO::getUserId,row.getUserId())
                    .eq(BarScoreFlowDO::getBizType,"PENALTY").eq(BarScoreFlowDO::getBizId,date.toEpochDay()))>0)continue;
            var last=dayStatMapper.selectList(new LambdaQueryWrapper<BarMemberDayStatDO>()
                    .eq(BarMemberDayStatDO::getShopId,shopId).eq(BarMemberDayStatDO::getUserId,row.getUserId()).gt(BarMemberDayStatDO::getPlayedCount,0)
                    .between(BarMemberDayStatDO::getBizDate,BarBusinessDay.bizDateOf(season.getStartTime()),date)
                    .orderByDesc(BarMemberDayStatDO::getBizDate).last("LIMIT 1"));
            if(last.isEmpty())continue;
            int penalty=BarTaskEngine.absentPenalty((int)java.time.temporal.ChronoUnit.DAYS.between(last.get(0).getBizDate(),date));
            if(penalty==0)continue;
            requireUninherited(shopId,season.getId());
            if(scoreFlowMapper.selectCount(new LambdaQueryWrapper<BarScoreFlowDO>().eq(BarScoreFlowDO::getShopId,shopId)
                    .eq(BarScoreFlowDO::getSeasonId,season.getId()).in(BarScoreFlowDO::getBizType,"SETTLE","PENALTY","ADJUST")
                    .gt(BarScoreFlowDO::getBizDate,date))>0)throw exception(OUT_OF_ORDER);
            int before=row.getScore();row=seasonService.addScore(row,penalty);
            insertFlow(shopId,row.getUserId(),season.getId(),penalty,row.getScore()-before,row.getScore(),"PENALTY",date.toEpochDay(),date,"连续缺席日结");n++;
        }
        dayCloseMapper.close(shopId,season.getId(),date);
        return n;
    }
    public List<LocalDate> closedDays(Long shopId,Long seasonId){
        seasonService.getSeason(shopId,seasonId);return dayCloseMapper.list(shopId,seasonId);
    }

    public PageResult<BarScoreFlowDO> scoreRecords(Long shopId,Long userId,Long seasonId,PageParam params){
        if(seasonId!=null)seasonService.getSeason(shopId,seasonId);
        var page=scoreFlowMapper.selectPage(new Page<>(params.getPageNo(),params.getPageSize()),new LambdaQueryWrapper<BarScoreFlowDO>()
                .eq(BarScoreFlowDO::getShopId,shopId).eq(BarScoreFlowDO::getUserId,userId).eq(seasonId!=null,BarScoreFlowDO::getSeasonId,seasonId).orderByDesc(BarScoreFlowDO::getId));
        return new PageResult<>(page.getRecords(),page.getTotal());
    }
    public record JourneyEntry(Long id,Long tournamentId,String tournamentName,Integer delta,Integer afterScore,String reason,LocalDate bizDate){}
    public List<JourneyEntry> journey(Long shopId,Long userId,Long seasonId){
        var params=new PageParam();params.setPageSize(50);return journeyPage(shopId,userId,seasonId,params).getList();
    }
    public PageResult<JourneyEntry> journeyPage(Long shopId,Long userId,Long seasonId,PageParam params){
        if(seasonId!=null)seasonService.getSeason(shopId,seasonId);
        var page=scoreFlowMapper.selectPage(new Page<>(params.getPageNo(),params.getPageSize()),new LambdaQueryWrapper<BarScoreFlowDO>()
                .eq(BarScoreFlowDO::getShopId,shopId).eq(BarScoreFlowDO::getUserId,userId).eq(seasonId!=null,BarScoreFlowDO::getSeasonId,seasonId)
                .eq(BarScoreFlowDO::getBizType,"SETTLE").orderByDesc(BarScoreFlowDO::getId));
        List<JourneyEntry> entries=new ArrayList<>();
        for(var f:page.getRecords()){
            var tasks=scoreFlowMapper.selectList(new LambdaQueryWrapper<BarScoreFlowDO>().eq(BarScoreFlowDO::getShopId,shopId)
                    .eq(BarScoreFlowDO::getUserId,userId).eq(BarScoreFlowDO::getSeasonId,f.getSeasonId()).eq(BarScoreFlowDO::getBizType,"TASK").eq(BarScoreFlowDO::getBizId,f.getBizId()));
            int extra=tasks.stream().mapToInt(BarScoreFlowDO::getDelta).sum();int after=tasks.isEmpty()?f.getAfterScore():tasks.get(tasks.size()-1).getAfterScore();
            entries.add(new JourneyEntry(f.getId(),f.getBizId(),getTournament(f.getBizId()).getName(),f.getDelta()+extra,after,f.getReason(),f.getBizDate()));
        }return new PageResult<>(entries,page.getTotal());
    }

    public Map<String,Object> rankCenter(Long shopId,Long userId){
        var season=seasonService.currentSeason(shopId);var ladder=seasonService.ladder(season.getId());
        Map<String,BarScoreRuleDO> effective=new LinkedHashMap<>();
        for(var rule:ruleMapper.selectList(new LambdaQueryWrapper<BarScoreRuleDO>().eq(BarScoreRuleDO::getShopId,shopId)
                .in(BarScoreRuleDO::getSeasonId,0L,season.getId()).eq(BarScoreRuleDO::getStatus,0).orderByAsc(BarScoreRuleDO::getSeasonId,BarScoreRuleDO::getId)))effective.put(rule.getFormatCode(),rule);
        Map<String,Object> vo=new LinkedHashMap<>();vo.put("season",season);vo.put("ladder",ladder);vo.put("rules",effective.values());
        if(userId!=null){
            var row=rankScoreMapper.selectOne(new LambdaQueryWrapper<BarRankScoreDO>().eq(BarRankScoreDO::getShopId,shopId).eq(BarRankScoreDO::getUserId,userId).eq(BarRankScoreDO::getSeasonId,season.getId()));
            int score=row==null?0:row.getScore();var tier=seasonService.tierOf(ladder,score);
            var next=ladder.stream().filter(t->t.getThreshold()>score).findFirst().orElse(null);
            Map<String,Object> my=new LinkedHashMap<>();my.put("score",score);my.put("tierName",tier.getName());my.put("nextThreshold",next==null?null:next.getThreshold());
            my.put("isMaxTier",next==null);my.put("tierGiftDesc",tier.getGiftDesc());
            LocalDate date=BarBusinessDay.bizDateOf(co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now());var today=stat(shopId,userId,date);
            my.put("firstWinReceived",today!=null&&today.getFirstWin()==1);my.put("playRewardReceived",today!=null&&today.getPlayedCount()>0);
            int play=playStreak(shopId,userId,date,season),top=previousTop3(shopId,userId,season.getId(),date);
            my.put("playStreak",play);my.put("playStreakCapped",play==60);my.put("top3Streak",top);my.put("top3StreakCapped",top==6);
            // 2026-11-10 店主口径：我的总榜名次（总榜=赛季累计积分；同分按名次并列规则由榜单排序口径决定，此处按“积分高于我的人数+1”）。
            long higher = rankScoreMapper.selectCount(new LambdaQueryWrapper<BarRankScoreDO>()
                    .eq(BarRankScoreDO::getShopId, shopId).eq(BarRankScoreDO::getSeasonId, season.getId())
                    .gt(BarRankScoreDO::getScore, score));
            my.put("rank", (int) higher + 1);
            vo.put("my",my);
        }return vo;
    }
    private BarScoreRuleDO findRule(Long shopId,Long seasonId,String code){
        var rules=ruleMapper.selectList(new LambdaQueryWrapper<BarScoreRuleDO>().eq(BarScoreRuleDO::getShopId,shopId)
                .eq(BarScoreRuleDO::getFormatCode,code).in(BarScoreRuleDO::getSeasonId,0L,seasonId).eq(BarScoreRuleDO::getStatus,0).orderByDesc(BarScoreRuleDO::getSeasonId).last("LIMIT 1"));
        return rules.isEmpty()?null:rules.get(0);
    }
}
