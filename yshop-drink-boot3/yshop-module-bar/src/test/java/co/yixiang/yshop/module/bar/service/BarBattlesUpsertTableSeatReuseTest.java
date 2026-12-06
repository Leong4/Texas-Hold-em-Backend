package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.bar.dal.dataobject.BarSeatDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarSeatMapper;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.TABLE_SEAT_RANGE_INVALID;

/**
 * 回归：桌台座位收缩必须物理删除。
 * 历史缺陷：收缩走 deleteById 软删（deleted=1 残留），而 uk_table_seat(table_id, seat_no)
 * 不含 deleted 位，扩回原座位数时 INSERT 撞残留行 → DuplicateKeyException → 保存失败。
 */
@Import({BarBattlesService.class, BarShopService.class})
@TestPropertySource(properties = {
        "spring.datasource.url=${bar.audit.jdbc-url:jdbc:h2:mem:barupsert;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;}",
        "spring.datasource.username=${bar.audit.jdbc-user:sa}",
        "spring.sql.init.schema-locations=${bar.audit.schema:classpath:/sql/bar_full_test.sql}",
        "spring.sql.init.mode=always"})
@Sql(scripts = "/sql/bar_full_clean.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
@Transactional // upsertTable 经由 lockShop 要求活动事务，测试自身开事务等价生产调用链
class BarBattlesUpsertTableSeatReuseTest extends BaseDbUnitTest {

    @Resource
    BarBattlesService battles;
    @Resource
    BarSeatMapper seatMapper;
    @Resource
    DataSource dataSource;
    @MockitoBean
    MemberUserApi members;

    static final long SHOP = 1001;

    @BeforeEach
    void setup() {
        new JdbcTemplate(dataSource).update(
                "INSERT INTO bar_shop(id,name,status) VALUES(1001,'upsert seat reuse shop',0)");
    }

    @Test
    void shrinkSeatsThenExpandBackReusesFreedSeatNumbers() {
        // 1. 创建 9 座桌台
        Long tableId = battles.upsertTable(SHOP, null, "T1", "回归测试桌", 9, 0);
        assertEquals(9, activeSeats(tableId).size());

        // 2. 缩到 6 座（7/8/9 号必须被物理删除，不留软删残留）
        battles.upsertTable(SHOP, tableId, "T1", "回归测试桌", 6, 0);
        assertEquals(6, activeSeats(tableId).size());

        // 3. 扩回 9 座：修复前会撞软删残留行的 uk_table_seat 唯一键 → DuplicateKeyException
        assertDoesNotThrow(() -> battles.upsertTable(SHOP, tableId, "T1", "回归测试桌", 9, 0));
        List<BarSeatDO> seats = activeSeats(tableId);
        assertEquals(9, seats.size());
        assertArrayEquals(new Integer[]{1, 2, 3, 4, 5, 6, 7, 8, 9},
                seats.stream().map(BarSeatDO::getSeatNo).toArray(Integer[]::new));
        assertTrue(seats.stream().noneMatch(s -> Boolean.TRUE.equals(s.getDeleted())));

        // 表级核验：全行（含软删位视角）恰为 9 行且全部 deleted=0，无任何残留
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertEquals(9L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM bar_seat WHERE table_id = ?", Long.class, tableId));
        assertEquals(9L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM bar_seat WHERE table_id = ? AND deleted = 0", Long.class, tableId));
    }

    @Test
    void rejectsTenSeatConfiguration() {
        assertServiceException(() -> battles.upsertTable(SHOP, null, "T10", "ten seat table", 10, 0),
                TABLE_SEAT_RANGE_INVALID);
        assertEquals(0L, new JdbcTemplate(dataSource).queryForObject(
                "SELECT COUNT(*) FROM bar_table WHERE shop_id=? AND table_code='T10'", Long.class, SHOP));
    }

    @Test
    void supportsEveryManagedSeatCountFromOneThroughNine() {
        Long tableId = null;
        for (int seatCount = 1; seatCount <= BarSeatDO.MAX_SEAT_NO; seatCount++) {
            tableId = battles.upsertTable(SHOP, tableId, "T1", "dynamic table", seatCount, 0);
            assertEquals(seatCount, activeSeats(tableId).size());
        }
        assertEquals(9L, new JdbcTemplate(dataSource).queryForObject(
                "SELECT COUNT(*) FROM bar_seat WHERE table_id = ? AND deleted = 0", Long.class, tableId));
    }

    @Test
    void legacyOutOfRangeSeatsAreHiddenWarnedAndPreserved() {
        Long tableId = battles.upsertTable(SHOP, null, "T1", "legacy table", 9, 0);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO bar_seat(id,shop_id,table_id,seat_no,status,deleted) VALUES(1001,?,?,10,0,0)",
                SHOP, tableId);
        jdbc.update("INSERT INTO bar_seat(id,shop_id,table_id,seat_no,status,deleted) VALUES(1002,?,?,11,0,1)",
                SHOP, tableId);

        var publicView = battles.view(SHOP).tables().get(0);
        var currentTable = battles.table(SHOP, tableId);
        assertEquals(9, publicView.seats().size());
        assertEquals(9, currentTable.seats().size());
        assertFalse(publicView.seats().stream().anyMatch(seat -> seat.seatNo() > 9));
        assertFalse(currentTable.seats().stream().anyMatch(seat -> seat.seatNo() > 9));
        assertNotNull(publicView.seatConfigWarning());
        assertNotNull(currentTable.seatConfigWarning());

        assertServiceException(() -> battles.upsertTable(SHOP, tableId, "T1", "legacy table", 9, 0),
                TABLE_SEAT_RANGE_INVALID);
        assertEquals(2L, jdbc.queryForObject("SELECT COUNT(*) FROM bar_seat WHERE table_id=? AND seat_no>9",
                Long.class, tableId));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM bar_seat WHERE table_id=? AND seat_no=10 AND deleted=0",
                Long.class, tableId));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM bar_seat WHERE table_id=? AND seat_no=11 AND deleted=1",
                Long.class, tableId));
    }

    private List<BarSeatDO> activeSeats(Long tableId) {
        return seatMapper.selectList(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getTableId, tableId)
                .gt(BarSeatDO::getSeatNo, 0)
                .orderByAsc(BarSeatDO::getSeatNo));
    }
}
