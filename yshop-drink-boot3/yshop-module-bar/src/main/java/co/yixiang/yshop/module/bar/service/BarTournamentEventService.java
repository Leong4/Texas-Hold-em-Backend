package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.module.bar.dal.dataobject.BarDealerDutyDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentEventDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarTournamentEventMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/** Small Bar-specific append-only event and draft-revision helper. */
@Service
@RequiredArgsConstructor
public class BarTournamentEventService {

    public static final String HANDOFF = "HANDOFF";
    public static final String SUBMITTED = "SUBMITTED";
    public static final String REJECTED = "REJECTED";
    public static final String APPROVED = "APPROVED";

    public static final String NONE = "NONE";
    public static final String PENDING = "PENDING";
    public static final String REJECTED_STATE = "REJECTED";

    private final BarTournamentEventMapper events;
    private final ObjectMapper objectMapper;

    public record ReviewInfo(String approvalState, String revision,
                             List<BarDealerSettleService.RankEntry> approvalRanks) {
        public ReviewInfo {
            approvalRanks = approvalRanks == null ? List.of() : List.copyOf(approvalRanks);
        }
    }

    private record HandoffSnapshot(Long fromDutyId, Long fromUserId, Long fromAdminUserId,
                                   Long toDutyId, Long toUserId, Long toAdminUserId) {}

    public void recordHandoff(BarTournamentDO round, BarDealerDutyDO oldDuty,
                              BarDealerDutyDO newDuty, Long actorUserId) {
        BarTournamentEventDO event = baseEvent(round, HANDOFF, "MEMBER", actorUserId);
        event.setFromDutyId(oldDuty == null ? null : oldDuty.getId());
        event.setToDutyId(newDuty.getId());
        event.setSnapshotJson(writeJson(new HandoffSnapshot(
                oldDuty == null ? null : oldDuty.getId(),
                oldDuty == null ? null : oldDuty.getUserId(),
                oldDuty == null ? null : oldDuty.getAdminUserId(),
                newDuty.getId(), newDuty.getUserId(), newDuty.getAdminUserId())));
        append(event);
    }

    public BarTournamentEventDO recordSubmission(BarTournamentDO round,
                                                 BarDealerSettleService.DraftVO draft,
                                                 Long actorUserId) {
        BarTournamentEventDO event = baseEvent(round, SUBMITTED, "MEMBER", actorUserId);
        event.setSnapshotJson(writeJson(draft));
        append(event);
        return event;
    }

    public void recordDecision(BarTournamentDO round, String eventType, Long adminUserId,
                               String revision, BarDealerSettleService.DraftVO draft) {
        if (!REJECTED.equals(eventType) && !APPROVED.equals(eventType)) {
            throw new IllegalArgumentException("Unsupported settlement review event type");
        }
        BarTournamentEventDO event = baseEvent(round, eventType, "ADMIN", adminUserId);
        event.setRelatedRevision(revision);
        event.setSnapshotJson(writeJson(draft));
        append(event);
    }

    /** Uses a persisted submit event ID, or a content fingerprint for pre-event legacy drafts. */
    public String revisionForDraft(Long tournamentId, BarDealerSettleService.DraftVO draft) {
        BarTournamentEventDO latestSubmission = latestSubmission(tournamentId);
        if (latestSubmission != null) {
            BarDealerSettleService.DraftVO submitted = readDraft(latestSubmission.getSnapshotJson());
            if (Objects.equals(submitted, draft)) {
                return "event:" + latestSubmission.getId();
            }
        }
        return "legacy:" + sha256(writeJson(draft));
    }

    public ReviewInfo reviewInfo(BarTournamentDO round) {
        if (round == null) return new ReviewInfo(NONE, null, List.of());
        BarDealerSettleService.DraftVO pending = readDraft(round.getResultJson());
        if (pending != null) {
            return new ReviewInfo(PENDING, revisionForDraft(round.getId(), pending), pending.ranks());
        }
        BarTournamentEventDO latest = latestReviewEvent(round.getId());
        if (latest == null || !REJECTED.equals(latest.getEventType())) {
            return new ReviewInfo(NONE, null, List.of());
        }
        BarDealerSettleService.DraftVO rejectedDraft = readDraft(latest.getSnapshotJson());
        if (rejectedDraft == null) {
            throw new IllegalStateException("Rejected settlement event has no valid draft snapshot");
        }
        return new ReviewInfo(REJECTED_STATE, latest.getRelatedRevision(), rejectedDraft.ranks());
    }

    public void populateAdminReview(BarTournamentDO round) {
        ReviewInfo review = reviewInfo(round);
        round.setApprovalState(review.approvalState());
        round.setRevision(review.revision());
    }

    private BarTournamentEventDO baseEvent(BarTournamentDO round, String eventType,
                                            String actorType, Long actorId) {
        if (round == null || round.getId() == null || actorId == null || actorId <= 0) {
            throw new IllegalArgumentException("Tournament and trusted actor are required for Bar events");
        }
        BarTournamentEventDO event = new BarTournamentEventDO();
        event.setShopId(round.getShopId());
        event.setTableId(round.getTableId());
        event.setTournamentId(round.getId());
        event.setEventType(eventType);
        event.setActorType(actorType);
        event.setActorId(actorId);
        event.setCreateTime(LocalDateTime.now());
        event.setDeleted(false);
        return event;
    }

    private void append(BarTournamentEventDO event) {
        if (events.insert(event) != 1 || event.getId() == null) {
            throw new IllegalStateException("Failed to persist Bar tournament event");
        }
    }

    private BarTournamentEventDO latestSubmission(Long tournamentId) {
        return events.selectList(new LambdaQueryWrapper<BarTournamentEventDO>()
                .eq(BarTournamentEventDO::getTournamentId, tournamentId)
                .eq(BarTournamentEventDO::getEventType, SUBMITTED)
                .orderByDesc(BarTournamentEventDO::getId).last("LIMIT 1"))
                .stream().findFirst().orElse(null);
    }

    private BarTournamentEventDO latestReviewEvent(Long tournamentId) {
        return events.selectList(new LambdaQueryWrapper<BarTournamentEventDO>()
                .eq(BarTournamentEventDO::getTournamentId, tournamentId)
                .in(BarTournamentEventDO::getEventType, List.of(SUBMITTED, REJECTED, APPROVED))
                .orderByDesc(BarTournamentEventDO::getId).last("LIMIT 1"))
                .stream().findFirst().orElse(null);
    }

    private BarDealerSettleService.DraftVO readDraft(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            BarDealerSettleService.DraftVO draft = objectMapper.readValue(
                    json, BarDealerSettleService.DraftVO.class);
            return draft != null && BarDealerSettleService.DRAFT_KIND.equals(draft.kind())
                    && draft.ranks() != null ? draft : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize Bar tournament audit snapshot", exception);
        }
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is not available", impossible);
        }
    }
}
