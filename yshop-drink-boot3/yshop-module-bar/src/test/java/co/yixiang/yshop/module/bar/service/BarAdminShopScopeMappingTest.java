package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.module.bar.dal.mysql.BarShopMapper;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BarAdminShopScopeMappingTest {
    @Test void mapsDistinctDomainsAndRejectsMissingOrSharedMapping() {
        var mapper = mock(BarShopMapper.class);
        var scope = new BarAdminShopScope(mock(BarAccess.class), mapper);
        when(mapper.activeList()).thenReturn(List.of(Map.of("id",1001L,"mallShopId",2L)));
        assertEquals(2L,scope.resolveMallShopId(1001L));
        assertThrows(RuntimeException.class,()->scope.resolveMallShopId(2L));
        assertThrows(RuntimeException.class,()->scope.resolveMallShopId(null));
        when(mapper.activeList()).thenReturn(List.of(Map.of("id",1001L)));
        assertThrows(RuntimeException.class,()->scope.resolveMallShopId(1001L));
        when(mapper.activeList()).thenReturn(List.of(Map.of("id",1001L,"mallShopId",2L),Map.of("id",1002L,"mallShopId",2L)));
        assertThrows(RuntimeException.class,()->scope.resolveMallShopId(1001L));
    }
}
