package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.bar.dal.dataobject.BarRewardRuleDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarScoreRuleDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarStaffBindingDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarStaffBindingMapper;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import co.yixiang.yshop.module.system.api.user.AdminUserApi;
import co.yixiang.yshop.module.system.api.user.dto.AdminUserRespDTO;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/**
 * 工作人员 B2b 管理端（B2b）H2 测试：员工绑定 CRUD 唯一性与逻辑删复位、
 * 赛制 upsert（shop+season+format 唯一）、奖励规则 upsert/delete 与校验。
 */
@Import({BarDealerManageService.class, BarAssetService.class, BarShopService.class})
@TestPropertySource(properties = {
        "spring.datasource.url=${bar.audit.jdbc-url:jdbc:h2:mem:bardealeradmin;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;}",
        "spring.datasource.username=${bar.audit.jdbc-user:sa}",
        "spring.sql.init.schema-locations=${bar.audit.schema:classpath:/sql/bar_full_test.sql}",
        "spring.sql.init.mode=always"})
@Sql(scripts = "/sql/bar_full_clean.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class BarDealerManageServiceTest extends BaseDbUnitTest {

    @Resource BarDealerManageService manage;
    @Resource BarStaffBindingMapper bindings;
    @Resource DataSource dataSource;
    @MockitoBean MemberUserApi members;
    @MockitoBean AdminUserApi admins;
    JdbcTemplate jdbc;

    static final long SHOP = 1001L, MEMBER = 90001L, ADMIN = 9003L, ADMIN_DISABLED = 7777L;

    @BeforeEach
    void setup() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO bar_shop(id,name,status) VALUES(1001,'admin shop',0)");
        jdbc.update("INSERT INTO bar_ticket_item(id,shop_id,name,denom_fen,status) VALUES(1,1001,'entrance',8800,0)");
        when(members.getUser(anyLong())).thenAnswer(call -> {
            var member = new MemberUserRespDTO();
            member.setId(call.getArgument(0));
            member.setNickname("玩家" + call.getArgument(0));
            member.setStatus(0);
            return member;
        });
        var admin = new AdminUserRespDTO();
        admin.setId(ADMIN);
        admin.setStatus(0);
        when(admins.getUser(ADMIN)).thenReturn(admin);
        var disabled = new AdminUserRespDTO();
        disabled.setId(ADMIN_DISABLED);
        disabled.setStatus(1);
        when(admins.getUser(ADMIN_DISABLED)).thenReturn(disabled);
        var second = new AdminUserRespDTO();
        second.setId(9100L);
        second.setStatus(0);
        when(admins.getUser(9100L)).thenReturn(second);
    }

    // ---------------- 员工绑定 ----------------

    @Test
    void bindingUpsertCreateUpdateAndRoleUniqueness() {
        Long id = manage.bindingUpsert(SHOP, MEMBER, ADMIN, "DEALER", null);
        assertTrue(id > 0);
        assertEquals(ADMIN, jdbc.queryForObject(
                "SELECT admin_user_id FROM bar_staff_binding WHERE id=?", Long.class, id));
        assertEquals(0, jdbc.queryForObject("SELECT status FROM bar_staff_binding WHERE id=?", Integer.class, id));
        jdbc.update("INSERT INTO bar_dealer_duty(shop_id,table_id,user_id,admin_user_id,status,claim_time) VALUES(1001,1,?,?,0,NOW())", MEMBER, ADMIN);

        // 同 shop+user+role 再录 = 换绑（同一条更新）
        Long rebound = manage.bindingUpsert(SHOP, MEMBER, 9100L, "DEALER", 1);
        assertEquals(id, rebound);
        assertEquals(9100L, jdbc.queryForObject("SELECT admin_user_id FROM bar_staff_binding WHERE id=?", Long.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_staff_binding WHERE id=?", Integer.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_dealer_duty WHERE user_id=?", Integer.class, MEMBER));
        assertNotNull(jdbc.queryForObject("SELECT release_time FROM bar_dealer_duty WHERE user_id=?", java.time.LocalDateTime.class, MEMBER));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_staff_binding", Integer.class));

        // 同会员不同角色 = 独立一行
        Long staffId = manage.bindingUpsert(SHOP, MEMBER, ADMIN, "STAFF", null);
        assertNotEquals(id, staffId);
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM bar_staff_binding", Integer.class));
        // 列表含两行
        List<BarStaffBindingDO> rows = manage.bindingList(SHOP);
        assertEquals(2, rows.size());

        // 角色枚举外拒绝
        assertServiceException(() -> manage.bindingUpsert(SHOP, MEMBER, ADMIN, "BOSS", null), DEALER_BINDING_INVALID);
        // 员工账号不存在 / 停用拒绝
        assertServiceException(() -> manage.bindingUpsert(SHOP, MEMBER, 9999L, "DEALER", null), DEALER_BINDING_INVALID);
        assertServiceException(() -> manage.bindingUpsert(SHOP, MEMBER, ADMIN_DISABLED, "DEALER", null), DEALER_BINDING_INVALID);
        // 非法状态值拒绝
        assertServiceException(() -> manage.bindingUpsert(SHOP, MEMBER, ADMIN, "DEALER", 2), INVALID_ARGUMENT);
    }

    @Test
    void bindingDeleteLogicalThenUpsertRestoresSameRow() {
        Long id = manage.bindingUpsert(SHOP, MEMBER, ADMIN, "DEALER", null);
        jdbc.update("INSERT INTO bar_dealer_duty(shop_id,table_id,user_id,admin_user_id,status,claim_time) VALUES(1001,1,?,?,0,NOW())", MEMBER, ADMIN);
        manage.bindingDelete(id, SHOP);
        // 逻辑删：MP 查询不可见，物理行 deleted=1
        assertNull(bindings.selectById(id));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_staff_binding WHERE id=? AND deleted=1", Integer.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_dealer_duty WHERE user_id=?", Integer.class, MEMBER));
        // 重新绑定同一键 → restore 同一行
        Long restored = manage.bindingUpsert(SHOP, MEMBER, ADMIN, "DEALER", null);
        assertEquals(id, restored);
        assertEquals(0, jdbc.queryForObject("SELECT deleted FROM bar_staff_binding WHERE id=?", Integer.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_staff_binding", Integer.class));
        // 跨店删除拒绝（行归属校验）
        jdbc.update("INSERT INTO bar_shop(id,name,status) VALUES(1002,'other',0)");
        assertServiceException(() -> manage.bindingDelete(id, 1002L), INVALID_ARGUMENT);
        assertServiceException(() -> manage.bindingDelete(999L, SHOP), INVALID_ARGUMENT);
    }

    // ---------------- 赛制 ----------------

    @Test
    void formatUpsertCreateThenUpdateSameCode() {
        Long id = manage.formatUpsert(SHOP, null, "MTT", "锦标赛", 1, 0, 10, 6, 3, 2);
        assertTrue(id > 0);
        assertEquals("锦标赛", jdbc.queryForObject(
                "SELECT format_name FROM bar_score_rule WHERE shop_id=1001 AND season_id=0 AND format_code='MTT'", String.class));
        assertEquals(10, jdbc.queryForObject(
                "SELECT first_point FROM bar_score_rule WHERE id=?", Integer.class, id));

        // 同 shop+season+format 再提 = 更新同一条
        Long updated = manage.formatUpsert(SHOP, 0L, "MTT", "锦标赛v2", 2, 1, 15, 8, 4, 5);
        assertEquals(id, updated);
        assertEquals("锦标赛v2", jdbc.queryForObject("SELECT format_name FROM bar_score_rule WHERE id=?", String.class, id));
        assertEquals(15, jdbc.queryForObject("SELECT first_point FROM bar_score_rule WHERE id=?", Integer.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_score_rule", Integer.class));

        // 非法积分越界拒绝
        assertServiceException(() -> manage.formatUpsert(SHOP, null, "HIGH", "高阶赛", 1, 0, 99999, 0, 0, 0), INVALID_ARGUMENT);
        assertServiceException(() -> manage.formatUpsert(SHOP, null, "", "空编码", 0, 0, 0, 0, 0, 0), INVALID_ARGUMENT);
    }

    @Test
    void formatListReturnsRulesWithRewards() {
        manage.formatUpsert(SHOP, null, "ENTERTAINMENT", "娱乐赛", 1, 0, 3, 2, 1, 1);
        manage.formatUpsert(SHOP, null, "MTT", "锦标赛", 1, 0, 10, 6, 3, 2);
        manage.rewardUpsert(SHOP, null, "ENTERTAINMENT", 1, "CHIP", null, 5L, null);
        manage.rewardUpsert(SHOP, null, "ENTERTAINMENT", 2, "BALANCE", null, 1000L, null);

        List<BarDealerManageService.FormatVO> list = manage.formatList(SHOP);
        assertEquals(2, list.size());
        BarDealerManageService.FormatVO entertainment = list.stream()
                .filter(vo -> "ENTERTAINMENT".equals(vo.rule().getFormatCode())).findFirst().orElseThrow();
        BarScoreRuleDO rule = entertainment.rule();
        assertEquals(3, rule.getFirstPoint());
        assertEquals(2, rule.getSecondPoint());
        assertEquals(1, rule.getThirdPoint());
        assertEquals(2, entertainment.rewards().size());
        assertTrue(entertainment.rewards().stream().allMatch(r -> "ENTERTAINMENT".equals(r.getFormatCode())));
        BarDealerManageService.FormatVO mtt = list.stream()
                .filter(vo -> "MTT".equals(vo.rule().getFormatCode())).findFirst().orElseThrow();
        assertTrue(mtt.rewards().isEmpty());
    }

    // ---------------- 奖励规则 ----------------

    @Test
    void rewardUpsertUpdateDeleteAndValidation() {
        manage.formatUpsert(SHOP, null, "ENTERTAINMENT", "娱乐赛", 1, 0, 3, 2, 1, 1);
        Long id = manage.rewardUpsert(SHOP, null, "ENTERTAINMENT", 1, "CHIP", null, 5L, null);
        assertTrue(id > 0);
        assertEquals(5L, jdbc.queryForObject("SELECT asset_amount FROM bar_reward_rule WHERE id=?", Long.class, id));

        // 同键再提 = 更新数量与状态
        Long updated = manage.rewardUpsert(SHOP, 0L, "ENTERTAINMENT", 1, "CHIP", 0L, 9L, 1);
        assertEquals(id, updated);
        assertEquals(9L, jdbc.queryForObject("SELECT asset_amount FROM bar_reward_rule WHERE id=?", Long.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_reward_rule WHERE id=?", Integer.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_reward_rule", Integer.class));

        // TICKET 必须带券种；券种有效时通过
        assertServiceException(() -> manage.rewardUpsert(SHOP, null, "ENTERTAINMENT", 2, "TICKET", 0L, 1L, null), INVALID_ARGUMENT);
        Long ticketRule = manage.rewardUpsert(SHOP, null, "ENTERTAINMENT", 2, "TICKET", 1L, 1L, null);
        assertNotEquals(id, ticketRule);
        // 未知资产类型
        assertServiceException(() -> manage.rewardUpsert(SHOP, null, "ENTERTAINMENT", 3, "BITCOIN", null, 1L, null), ASSET_TYPE_INVALID);
        // 数量非法
        assertServiceException(() -> manage.rewardUpsert(SHOP, null, "ENTERTAINMENT", 3, "CHIP", null, 0L, null), DEALER_REWARD_RULE_INVALID);
        assertServiceException(() -> manage.rewardUpsert(SHOP, null, "ENTERTAINMENT", 3, "CHIP", null, -1L, null), DEALER_REWARD_RULE_INVALID);
        // 名次越界
        assertServiceException(() -> manage.rewardUpsert(SHOP, null, "ENTERTAINMENT", 4, "CHIP", null, 1L, null), INVALID_ARGUMENT);

        // 逻辑删后格式列表不含；再 upsert 复位同行
        manage.rewardDelete(id, SHOP);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_reward_rule WHERE id=? AND deleted=0", Integer.class, id));
        List<BarRewardRuleDO> visible = manage.formatList(SHOP).get(0).rewards();
        assertEquals(1, visible.size()); // 仅剩 TICKET 规则
        Long restored = manage.rewardUpsert(SHOP, null, "ENTERTAINMENT", 1, "CHIP", null, 5L, null);
        assertEquals(id, restored);
        assertEquals(0, jdbc.queryForObject("SELECT deleted FROM bar_reward_rule WHERE id=?", Integer.class, id));
        // 跨店删除拒绝（行归属校验）
        jdbc.update("INSERT INTO bar_shop(id,name,status) VALUES(2002,'reward other',0)");
        assertServiceException(() -> manage.rewardDelete(id, 2002L), INVALID_ARGUMENT);
    }

    @Test
    void manageGuardsOnMissingShopAndMember() {
        assertServiceException(() -> manage.bindingList(9999L), SHOP_NOT_FOUND);
        assertServiceException(() -> manage.bindingUpsert(9999L, MEMBER, ADMIN, "DEALER", null), SHOP_NOT_FOUND);
        // 会员不存在/停用拒绝（mock 默认 status=0，这里显式给停用会员）
        when(members.getUser(88888L)).thenReturn(null);
        assertServiceException(() -> manage.bindingUpsert(SHOP, 88888L, ADMIN, "DEALER", null), MEMBER_NOT_FOUND);
        // 赛制列表空态
        assertTrue(manage.formatList(SHOP).isEmpty());
        Map<String, Object> row = jdbc.queryForMap("SELECT COUNT(*) AS c FROM bar_reward_rule");
        assertEquals(0L, ((Number) row.get("c")).longValue());
    }
}
