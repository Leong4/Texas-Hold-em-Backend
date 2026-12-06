package co.yixiang.yshop.module.coupon.service.couponuser;

import co.yixiang.yshop.framework.common.enums.CommonStatusEnum;
import co.yixiang.yshop.framework.common.enums.UserTypeEnum;
import co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.security.core.LoginUser;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.coupon.controller.admin.couponuser.vo.*;
import co.yixiang.yshop.module.coupon.dal.dataobject.coupon.CouponDO;
import co.yixiang.yshop.module.coupon.dal.dataobject.couponuser.CouponUserDO;
import co.yixiang.yshop.module.coupon.dal.mysql.coupon.CouponMapper;
import co.yixiang.yshop.module.coupon.dal.mysql.couponuser.CouponUserMapper;
import co.yixiang.yshop.module.coupon.service.coupon.CouponReceivePolicy;
import co.yixiang.yshop.module.coupon.service.scope.CouponShopScope;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import co.yixiang.yshop.module.store.dal.dataobject.storeshop.StoreShopDO;
import co.yixiang.yshop.module.store.dal.mysql.storeshop.StoreShopMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.util.StringUtils;

import jakarta.annotation.Resource;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.coupon.enums.ErrorCodeConstants.COUPON_NOT_EXISTS;
import static co.yixiang.yshop.module.coupon.enums.ErrorCodeConstants.COUPON_RECEIVE_ZERO;

/** Store-scoped coupon receipt operations. Legacy client-supplied snapshot writes are disabled. */
@Service
@Validated
public class CouponUserServiceImpl implements CouponUserService {

    @Resource
    private CouponUserMapper userMapper;
    @Resource
    private CouponMapper couponMapper;
    @Resource
    private StoreShopMapper storeShopMapper;
    @Resource
    private MemberUserApi memberUserApi;
    @Resource
    private CouponShopScope shopScope;

    /** A client-controlled receipt snapshot is never a supported grant path. */
    @Override
    public Integer createUser(CouponUserCreateReqVO createReqVO) {
        throw forbidden();
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    public CouponUserIssueRespVO issue(CouponUserIssueReqVO reqVO) {
        if (reqVO == null || !positiveInt(reqVO.getCouponId()) || !positiveInt(reqVO.getUserId())
                || reqVO.getMallShopId() == null || reqVO.getMallShopId() <= 0) throw forbidden();

        LoginUser loginUser = SecurityFrameworkUtils.getLoginUser();
        if (loginUser == null || loginUser.getId() == null || loginUser.getId() <= 0
                || loginUser.getTenantId() == null || loginUser.getTenantId() <= 0
                || !UserTypeEnum.ADMIN.getValue().equals(loginUser.getUserType())) throw forbidden();

        Long mallShopId = shopScope.requireAuthorizedMallShop(reqVO.getMallShopId());
        StoreShopDO shop = storeShopMapper.selectById(mallShopId);
        if (shop == null || Boolean.TRUE.equals(shop.getDeleted()) || !mallShopId.equals(shop.getId())
                || !StringUtils.hasText(shop.getName())) {
            throw forbidden();
        }

        MemberUserRespDTO member = memberUserApi.getUser(reqVO.getUserId());
        if (member == null || !reqVO.getUserId().equals(member.getId())
                || !CommonStatusEnum.ENABLE.getStatus().equals(member.getStatus())
                || member.getTenantId() == null || member.getTenantId() <= 0
                || !loginUser.getTenantId().equals(member.getTenantId())) throw forbidden();

        // This lock is also acquired by AppCouponServiceImpl.receive. It serializes inventory
        // consumption and the one-receipt-per-member/coupon check across both entry points.
        CouponDO coupon = couponMapper.selectByIdForUpdate(reqVO.getCouponId());
        if (coupon == null || Boolean.TRUE.equals(coupon.getDeleted())
                || !reqVO.getCouponId().equals(coupon.getId())) throw exception(COUPON_NOT_EXISTS);
        if (!shopScope.templateAppliesTo(coupon.getShopId(), mallShopId, true)
                || !CouponReceivePolicy.isSupportedTemplate(coupon)) throw forbidden();

        List<CouponUserDO> existing = userMapper.selectIssueReceipts(
                reqVO.getUserId().intValue(), reqVO.getCouponId().intValue());
        if (existing != null && !existing.isEmpty()) {
            if (existing.size() == 1) {
                CouponUserDO receipt = existing.get(0);
                if (receipt != null && receipt.getId() != null && receipt.getId() > 0
                        && Objects.equals(reqVO.getUserId().intValue(), receipt.getUserId())
                        && Objects.equals(reqVO.getCouponId().intValue(), receipt.getCouponId())
                        && !Boolean.TRUE.equals(receipt.getDeleted())
                        && mallShopId.toString().equals(receipt.getShopId())) {
                    return new CouponUserIssueRespVO(receipt.getId(), true);
                }
            }
            // Legacy unscoped, cross-store, or duplicate rows cannot be converted into a success.
            throw forbidden();
        }

        LocalDateTime now = LocalDateTime.now();
        if (!CouponReceivePolicy.isActiveAt(coupon, now)) throw exception(COUPON_NOT_EXISTS);
        if (!CouponReceivePolicy.hasInventory(coupon)) throw exception(COUPON_RECEIVE_ZERO);
        int nextReceive = coupon.getReceive() + 1;
        CouponUserDO receipt = snapshot(coupon, mallShopId, shop.getName(),
                reqVO.getUserId().intValue(), reqVO.getCouponId().intValue());
        if (userMapper.insert(receipt) != 1 || receipt.getId() == null || receipt.getId() <= 0) {
            throw exception(COUPON_RECEIVE_ZERO);
        }
        coupon.setReceive(nextReceive);
        if (couponMapper.updateById(coupon) != 1) throw exception(COUPON_RECEIVE_ZERO);
        return new CouponUserIssueRespVO(receipt.getId(), false);
    }

    private CouponUserDO snapshot(CouponDO coupon, Long mallShopId, String shopName,
                                  Integer userId, Integer couponId) {
        CouponUserDO receipt = new CouponUserDO();
        receipt.setShopId(mallShopId.toString());
        receipt.setShopName(shopName);
        receipt.setTitle(coupon.getTitle());
        receipt.setLeast(coupon.getLeast());
        receipt.setValue(coupon.getValue());
        receipt.setStartTime(coupon.getStartTime());
        receipt.setEndTime(coupon.getEndTime());
        receipt.setType(coupon.getType());
        receipt.setScore(coupon.getScore());
        // 折扣/范围字段随模板快照落库，结算只读用户券行，不回查模板。
        receipt.setDiscountType(coupon.getDiscountType());
        receipt.setDiscountPercent(coupon.getDiscountPercent());
        receipt.setMaxDiscountFen(coupon.getMaxDiscountFen());
        receipt.setScopeType(coupon.getScopeType());
        receipt.setScopeProductIds(coupon.getScopeProductIds());
        receipt.setInstructions(coupon.getInstructions());
        receipt.setImage(coupon.getImage());
        receipt.setUserId(userId);
        receipt.setStatus(0);
        receipt.setCouponId(couponId);
        // A manual grant is not an exchange-code redemption.
        receipt.setExchangeCode(null);
        return receipt;
    }

    private static boolean positiveInt(Long value) {
        return value != null && value > 0 && value <= Integer.MAX_VALUE;
    }

    @Override
    public void updateUser(CouponUserUpdateReqVO updateReqVO) {
        throw forbidden();
    }

    @Override
    public void deleteUser(Integer id) {
        throw forbidden();
    }

    @Override
    public CouponUserDO getUser(Integer id) {
        if (id == null || id <= 0) throw forbidden();
        Long shopId = shopScope.requireSoleAuthorizedMallShop();
        CouponUserDO receipt = userMapper.selectById(id);
        if (receipt == null || !shopId.toString().equals(receipt.getShopId())) throw exception(COUPON_NOT_EXISTS);
        return receipt;
    }

    @Override
    public List<CouponUserDO> getUserList(Integer couponId) {
        if (couponId == null || couponId <= 0) throw forbidden();
        CouponUserExportReqVO reqVO = new CouponUserExportReqVO();
        reqVO.setCouponId(couponId);
        reqVO.setShopId(shopScope.requireSoleAuthorizedMallShop().toString());
        return userMapper.selectList(reqVO);
    }

    @Override
    public PageResult<CouponUserDO> getUserPage(CouponUserPageReqVO pageReqVO) {
        if (pageReqVO == null) throw forbidden();
        pageReqVO.setShopId(shopScope.requireSoleAuthorizedMallShop().toString());
        return userMapper.selectPage(pageReqVO);
    }

    @Override
    public List<CouponUserDO> getUserList(CouponUserExportReqVO exportReqVO) {
        if (exportReqVO == null) throw forbidden();
        exportReqVO.setShopId(shopScope.requireSoleAuthorizedMallShop().toString());
        return userMapper.selectList(exportReqVO);
    }

    private static RuntimeException forbidden() {
        return exception(GlobalErrorCodeConstants.FORBIDDEN);
    }
}
