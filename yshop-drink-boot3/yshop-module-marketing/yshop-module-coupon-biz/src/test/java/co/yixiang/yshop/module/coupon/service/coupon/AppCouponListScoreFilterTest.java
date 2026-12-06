package co.yixiang.yshop.module.coupon.service.coupon;

import co.yixiang.yshop.module.coupon.dal.dataobject.coupon.CouponDO;
import co.yixiang.yshop.module.coupon.dal.mysql.coupon.CouponMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AppCouponListScoreFilterTest {

    @Test
    void claimableCouponQueryKeepsOnlyNullOrZeroScoreTemplates() {
        if (TableInfoHelper.getTableInfo(CouponDO.class) == null) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), CouponDO.class);
        }
        CouponMapper mapper = mock(CouponMapper.class);
        doAnswer(invocation -> invocation.getArgument(0))
                .when(mapper).selectPage(any(Page.class), any(Wrapper.class));
        AppCouponServiceImpl service = new AppCouponServiceImpl();
        ReflectionTestUtils.setField(service, "couponMapper", mapper);
        ReflectionTestUtils.setField(service, "baseMapper", mapper);

        service.getNotList(33L, 2L, 1, 10);

        var wrapper = org.mockito.ArgumentCaptor.forClass(AbstractWrapper.class);
        verify(mapper).selectPage(any(Page.class), wrapper.capture());
        String sql = wrapper.getValue().getSqlSegment().toLowerCase();
        assertTrue(sql.contains("score is null"), sql);
        assertTrue(sql.contains("score ="), sql);
        assertTrue(wrapper.getValue().getParamNameValuePairs().containsValue(0));
    }
}
