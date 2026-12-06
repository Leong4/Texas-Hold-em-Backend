package co.yixiang.yshop.module.coupon.service.coupon;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.ObjectUtil;
import co.yixiang.yshop.framework.common.enums.ShopCommonEnum;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.common.util.object.ObjectUtils;
import co.yixiang.yshop.framework.mybatis.core.query.LambdaQueryWrapperX;
import co.yixiang.yshop.module.coupon.controller.admin.coupon.vo.CouponCreateReqVO;
import co.yixiang.yshop.module.coupon.controller.admin.coupon.vo.CouponExportReqVO;
import co.yixiang.yshop.module.coupon.controller.admin.coupon.vo.CouponPageReqVO;
import co.yixiang.yshop.module.coupon.controller.admin.coupon.vo.CouponUpdateReqVO;
import co.yixiang.yshop.module.coupon.controller.app.coupon.vo.AppCouponVO;
import co.yixiang.yshop.module.coupon.controller.app.coupon.vo.AppMyCouponVO;
import co.yixiang.yshop.module.coupon.convert.coupon.CouponConvert;
import co.yixiang.yshop.module.coupon.convert.couponuser.CouponUserConvert;
import co.yixiang.yshop.module.coupon.dal.dataobject.coupon.CouponDO;
import co.yixiang.yshop.module.coupon.dal.dataobject.couponuser.CouponUserDO;
import co.yixiang.yshop.module.coupon.dal.mysql.coupon.CouponMapper;
import co.yixiang.yshop.module.coupon.dal.mysql.couponuser.CouponUserMapper;
import co.yixiang.yshop.module.coupon.service.couponuser.AppCouponUserService;
import co.yixiang.yshop.module.store.dal.dataobject.storeshop.StoreShopDO;
import co.yixiang.yshop.module.store.dal.mysql.storeshop.StoreShopMapper;
import co.yixiang.yshop.module.system.api.logger.dto.OperateLogCreateReqDTO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import jakarta.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.coupon.enums.ErrorCodeConstants.*;

/**
 * 优惠券 Service 实现类
 *
 * @author yshop
 */
@Service
@Validated
public class AppCouponServiceImpl extends ServiceImpl<CouponMapper, CouponDO> implements AppCouponService {

    @Resource
    private CouponMapper couponMapper;
    @Resource
    private CouponUserMapper couponUserMapper;
    @Resource
    private AppCouponUserService appCouponUserService;


    /**
     * 获取未被领取优惠券
     * @param shopId 店铺id
     * @param page
     * @param pagesize
     * @return
     */
    @Override
    public List<AppCouponVO> getNotList(Long uid, Long shopId, int page, int pagesize) {
        LocalDateTime nowTime = LocalDateTime.now();
        Page<CouponDO> pageModel = new Page<>(page, pagesize);
        LambdaQueryWrapperX<CouponDO> wrapper = new LambdaQueryWrapperX<>();
        wrapper.eqIfPresent(CouponDO::getShopId, shopId)
                .gt(CouponDO::getEndTime,nowTime)
                .and(score -> score.isNull(CouponDO::getScore).or().eq(CouponDO::getScore, 0))
                .orderByDesc(CouponDO::getWeigh);
        IPage<CouponDO> pageList = this.baseMapper.selectPage(pageModel, wrapper);
        List<AppCouponVO> list = new ArrayList<>();
        for (CouponDO couponDO : pageList.getRecords()) {
            AppCouponVO appCouponVO = CouponConvert.INSTANCE.convert01(couponDO);
            long count = appCouponUserService.count(new LambdaQueryWrapper<CouponUserDO>()
                    .eq(CouponUserDO::getUserId,uid).eq(CouponUserDO::getCouponId,couponDO.getId()));
            if(count > 0){
                appCouponVO.setIsReceive(ShopCommonEnum.DEFAULT_1.getValue());
            }else {
                appCouponVO.setIsReceive(ShopCommonEnum.DEFAULT_0.getValue());
            }
            list.add(appCouponVO);
        }
        return list;
    }

    /**
     * 领取优惠券
     * @param uid 用户ID
     * @param id  优惠券ID
     * @param code 兑换码
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    public void receive(Long uid, Long id, String code) {
        if (uid == null || uid <= 0 || uid > Integer.MAX_VALUE
                || (id != null && (id <= 0 || id > Integer.MAX_VALUE))) {
            throw exception(COUPON_NOT_EXISTS);
        }
        CouponDO couponDO = null;
        if(id != null){
            couponDO = couponMapper.selectByIdForUpdate(id);
        }else {
            List<CouponDO> matchingCodes = code == null || code.isBlank()
                    ? List.of() : couponMapper.selectByExchangeCodeForUpdate(code);
            if (matchingCodes.size() == 1) couponDO = matchingCodes.get(0);
        }
        if(couponDO == null){
            throw exception(COUPON_NOT_EXISTS);
        }
        if (couponDO.getId() == null || couponDO.getId() <= 0 || couponDO.getId() > Integer.MAX_VALUE) {
            throw exception(COUPON_NOT_EXISTS);
        }
        List<CouponUserDO> existingReceipts = couponUserMapper.selectIssueReceipts(
                uid.intValue(), couponDO.getId().intValue());
        if(existingReceipts != null && !existingReceipts.isEmpty()){
            throw exception(COUPON_RECEIVED);
        }

        if (!CouponReceivePolicy.isSupportedTemplate(couponDO)
                || !CouponReceivePolicy.isActiveAt(couponDO, LocalDateTime.now())) {
            throw exception(COUPON_NOT_EXISTS);
        }
        if (!CouponReceivePolicy.hasInventory(couponDO)) throw exception(COUPON_RECEIVE_ZERO);


        CouponUserDO couponUserDO = BeanUtil.copyProperties(couponDO,CouponUserDO.class,"id");

        couponUserDO.setUserId(uid.intValue());
        couponUserDO.setCouponId(couponDO.getId().intValue());
        couponUserDO.setEndTime(couponDO.getEndTime());
        couponUserDO.setExchangeCode(code);
        couponUserDO.setStatus(0);
        if (!appCouponUserService.save(couponUserDO)) throw exception(COUPON_RECEIVE_ZERO);

        int newRecive = couponDO.getReceive() + 1;
        couponDO.setReceive(newRecive);
        if (couponMapper.updateById(couponDO) != 1) throw exception(COUPON_RECEIVE_ZERO);

    }

}
