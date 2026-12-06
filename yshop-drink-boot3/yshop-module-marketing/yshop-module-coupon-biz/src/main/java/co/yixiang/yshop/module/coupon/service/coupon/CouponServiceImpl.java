package co.yixiang.yshop.module.coupon.service.coupon;

import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.mybatis.core.query.LambdaQueryWrapperX;
import co.yixiang.yshop.module.coupon.controller.admin.coupon.vo.CouponBaseVO;
import co.yixiang.yshop.module.coupon.controller.admin.coupon.vo.CouponCreateReqVO;
import co.yixiang.yshop.module.coupon.controller.admin.coupon.vo.CouponExportReqVO;
import co.yixiang.yshop.module.coupon.controller.admin.coupon.vo.CouponPageReqVO;
import co.yixiang.yshop.module.coupon.controller.admin.coupon.vo.CouponUpdateReqVO;
import co.yixiang.yshop.module.coupon.convert.coupon.CouponConvert;
import co.yixiang.yshop.module.coupon.dal.dataobject.coupon.CouponDO;
import co.yixiang.yshop.module.coupon.dal.mysql.coupon.CouponMapper;
import co.yixiang.yshop.module.coupon.service.scope.CouponShopScope;
import co.yixiang.yshop.module.store.dal.dataobject.storeshop.StoreShopDO;
import co.yixiang.yshop.module.store.dal.mysql.storeshop.StoreShopMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.util.StringUtils;

import jakarta.annotation.Resource;
import java.time.LocalDateTime;
import java.util.List;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.coupon.enums.ErrorCodeConstants.COUPON_NOT_EXISTS;

/** Coupon template operations bound to the current account's explicit bar-to-mall mapping. */
@Service
@Validated
public class CouponServiceImpl implements CouponService {

    /** 优惠方式:0=满减(现有行为),1=折扣。 */
    private static final int DISCOUNT_TYPE_REDUCTION = 0;
    private static final int DISCOUNT_TYPE_DISCOUNT = 1;
    /** 适用范围:0=整单(不指定商品),1=指定商品。 */
    private static final int SCOPE_WHOLE_ORDER = 0;
    private static final int SCOPE_SPECIFIED_PRODUCT = 1;
    /** 指定商品范围最多可选商品数。 */
    private static final int MAX_SCOPE_PRODUCT_IDS = 50;

    @Resource
    private CouponMapper Mapper;
    @Resource
    private StoreShopMapper storeShopMapper;
    @Resource
    private CouponShopScope shopScope;

    @Override
    public Long create(CouponCreateReqVO createReqVO) {
        if (createReqVO == null) throw forbidden();
        Long requestedShopId = shopScope.parseDedicatedShopId(createReqVO.getShopId());
        Long mallShopId = shopScope.requireAuthorizedMallShop(requestedShopId);
        StoreShopDO shop = requireStoreShop(mallShopId);
        validateTemplateInput(createReqVO.getTitle(), createReqVO.getLeast(), createReqVO.getValue(),
                createReqVO.getStartTime(), createReqVO.getEndTime(), createReqVO.getDistribute(),
                createReqVO.getLimit(), createReqVO.getType(), createReqVO.getIsSwitch(), createReqVO.getScore());
        normalizeAndValidateDiscountFields(createReqVO);

        CouponDO coupon = CouponConvert.INSTANCE.convert(createReqVO);
        coupon.setShopId(mallShopId.toString());
        coupon.setShopName(shop.getName());
        // 2026-11-12：候选库 instructions 列 NOT NULL 无默认值，客户端不传该字段时兜底空串
        // （否则 INSERT 缺列报 DataIntegrityViolation，工作台建券 500）。
        if (coupon.getInstructions() == null) coupon.setInstructions("");
        // The client can define the offer and its total issuance, never its consumed counter.
        coupon.setReceive(0);
        Mapper.insert(coupon);
        return coupon.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(CouponUpdateReqVO updateReqVO) {
        if (updateReqVO == null || updateReqVO.getId() == null || updateReqVO.getId() <= 0) throw forbidden();
        CouponDO existing = Mapper.selectByIdForUpdate(updateReqVO.getId());
        if (existing == null) throw exception(COUPON_NOT_EXISTS);
        if (!Integer.valueOf(0).equals(existing.getType()) && !Integer.valueOf(1).equals(existing.getType())) {
            throw forbidden(); // Keep legacy takeout templates readable, not editable.
        }

        Long originalShopId = shopScope.parseDedicatedShopId(existing.getShopId());
        shopScope.requireAuthorizedMallShop(originalShopId);
        if (updateReqVO.getShopId() != null && !originalShopId.toString().equals(updateReqVO.getShopId())) {
            throw forbidden();
        }
        // Positive legacy templates remain readable as-is, but this disabled points path cannot edit them.
        if (!CouponReceivePolicy.isFreeScore(existing.getScore())
                || !CouponReceivePolicy.isFreeScore(updateReqVO.getScore())) throw forbidden();
        if (existing.getReceive() == null || existing.getReceive() < 0) throw forbidden();
        validateTemplateInput(updateReqVO.getTitle(), updateReqVO.getLeast(), updateReqVO.getValue(),
                updateReqVO.getStartTime(), updateReqVO.getEndTime(), updateReqVO.getDistribute(),
                updateReqVO.getLimit(), updateReqVO.getType(), updateReqVO.getIsSwitch(), updateReqVO.getScore());
        normalizeAndValidateDiscountFields(updateReqVO);
        // 内测 #007：发行数量 0=不限量，不受已领取数约束；非 0 时不得低于已领取数。
        if (updateReqVO.getDistribute() > 0 && updateReqVO.getDistribute() < existing.getReceive()) throw forbidden();

        StoreShopDO shop = requireStoreShop(originalShopId);
        CouponDO update = CouponConvert.INSTANCE.convert(updateReqVO);
        update.setId(existing.getId());
        update.setShopId(existing.getShopId());
        update.setShopName(shop.getName());
        update.setReceive(existing.getReceive());
        if (Mapper.updateById(update) != 1) throw forbidden();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        if (id == null || id <= 0) throw forbidden();
        CouponDO existing = Mapper.selectByIdForUpdate(id);
        if (existing == null) throw exception(COUPON_NOT_EXISTS);
        if (!Integer.valueOf(0).equals(existing.getType()) && !Integer.valueOf(1).equals(existing.getType())) {
            throw forbidden(); // Keep legacy takeout templates readable, not deletable.
        }
        Long shopId = shopScope.parseDedicatedShopId(existing.getShopId());
        shopScope.requireAuthorizedMallShop(shopId);
        if (!CouponReceivePolicy.isFreeScore(existing.getScore())) throw forbidden();
        if (!Integer.valueOf(0).equals(existing.getReceive())) throw forbidden();
        if (Mapper.deleteById(id) != 1) throw forbidden();
    }

    @Override
    public CouponDO get(Long id) {
        Long mallShopId = shopScope.requireSoleAuthorizedMallShop();
        CouponDO coupon = id == null || id <= 0 ? null : Mapper.selectById(id);
        if (coupon == null) throw exception(COUPON_NOT_EXISTS);
        if (!shopScope.templateAppliesTo(coupon.getShopId(), mallShopId, true)) throw exception(COUPON_NOT_EXISTS);
        return coupon;
    }

    @Override
    public List<CouponDO> getList() {
        Long mallShopId = shopScope.requireSoleAuthorizedMallShop();
        return Mapper.selectList(new LambdaQueryWrapper<CouponDO>()
                .and(wrapper -> wrapper.eq(CouponDO::getShopId, mallShopId.toString())
                        .or().eq(CouponDO::getShopId, "0"))
                .orderByDesc(CouponDO::getId));
    }

    @Override
    public PageResult<CouponDO> getPage(CouponPageReqVO pageReqVO) {
        if (pageReqVO == null) throw forbidden();
        Long mallShopId = shopScope.requireSoleAuthorizedMallShop();
        validateShopFilter(pageReqVO.getShopId(), mallShopId);
        return Mapper.selectPage(pageReqVO, pageWrapper(pageReqVO, mallShopId));
    }

    @Override
    public List<CouponDO> getList(CouponExportReqVO exportReqVO) {
        if (exportReqVO == null) throw forbidden();
        Long mallShopId = shopScope.requireSoleAuthorizedMallShop();
        validateShopFilter(exportReqVO.getShopId(), mallShopId);
        return Mapper.selectList(exportWrapper(exportReqVO, mallShopId));
    }

    private LambdaQueryWrapperX<CouponDO> pageWrapper(CouponPageReqVO req, Long mallShopId) {
        LambdaQueryWrapperX<CouponDO> wrapper = new LambdaQueryWrapperX<>();
        appendScope(wrapper, req.getShopId(), mallShopId);
        return wrapper.likeIfPresent(CouponDO::getShopName, req.getShopName())
                .eqIfPresent(CouponDO::getTitle, req.getTitle())
                .eqIfPresent(CouponDO::getIsSwitch, req.getIsSwitch())
                .eqIfPresent(CouponDO::getLeast, req.getLeast())
                .eqIfPresent(CouponDO::getValue, req.getValue())
                .betweenIfPresent(CouponDO::getStartTime, req.getStartTime())
                .betweenIfPresent(CouponDO::getEndTime, req.getEndTime())
                .betweenIfPresent(CouponDO::getCreateTime, req.getCreateTime())
                .eqIfPresent(CouponDO::getWeigh, req.getWeigh())
                .eqIfPresent(CouponDO::getType, req.getType())
                .eqIfPresent(CouponDO::getExchangeCode, req.getExchangeCode())
                .eqIfPresent(CouponDO::getReceive, req.getReceive())
                .eqIfPresent(CouponDO::getDistribute, req.getDistribute())
                .eqIfPresent(CouponDO::getScore, req.getScore())
                .eqIfPresent(CouponDO::getInstructions, req.getInstructions())
                .eqIfPresent(CouponDO::getImage, req.getImage())
                .eqIfPresent(CouponDO::getLimit, req.getLimit())
                .orderByDesc(CouponDO::getId);
    }

    private LambdaQueryWrapperX<CouponDO> exportWrapper(CouponExportReqVO req, Long mallShopId) {
        LambdaQueryWrapperX<CouponDO> wrapper = new LambdaQueryWrapperX<>();
        appendScope(wrapper, req.getShopId(), mallShopId);
        return wrapper.likeIfPresent(CouponDO::getShopName, req.getShopName())
                .eqIfPresent(CouponDO::getTitle, req.getTitle())
                .eqIfPresent(CouponDO::getIsSwitch, req.getIsSwitch())
                .eqIfPresent(CouponDO::getLeast, req.getLeast())
                .eqIfPresent(CouponDO::getValue, req.getValue())
                .betweenIfPresent(CouponDO::getStartTime, req.getStartTime())
                .betweenIfPresent(CouponDO::getEndTime, req.getEndTime())
                .betweenIfPresent(CouponDO::getCreateTime, req.getCreateTime())
                .eqIfPresent(CouponDO::getWeigh, req.getWeigh())
                .eqIfPresent(CouponDO::getType, req.getType())
                .eqIfPresent(CouponDO::getExchangeCode, req.getExchangeCode())
                .eqIfPresent(CouponDO::getReceive, req.getReceive())
                .eqIfPresent(CouponDO::getDistribute, req.getDistribute())
                .eqIfPresent(CouponDO::getScore, req.getScore())
                .eqIfPresent(CouponDO::getInstructions, req.getInstructions())
                .eqIfPresent(CouponDO::getImage, req.getImage())
                .eqIfPresent(CouponDO::getLimit, req.getLimit())
                .orderByDesc(CouponDO::getId);
    }

    private void appendScope(LambdaQueryWrapperX<CouponDO> wrapper, String requestedShopId, Long mallShopId) {
        if ("0".equals(requestedShopId)) {
            wrapper.eq(CouponDO::getShopId, "0");
        } else if (requestedShopId != null && !requestedShopId.isBlank()) {
            wrapper.eq(CouponDO::getShopId, mallShopId.toString());
        } else {
            wrapper.and(scope -> scope.eq(CouponDO::getShopId, mallShopId.toString())
                    .or().eq(CouponDO::getShopId, "0"));
        }
    }

    private void validateShopFilter(String requestedShopId, Long mallShopId) {
        if (requestedShopId != null && !requestedShopId.isBlank()
                && !"0".equals(requestedShopId) && !mallShopId.toString().equals(requestedShopId)) {
            throw forbidden();
        }
    }

    private StoreShopDO requireStoreShop(Long mallShopId) {
        StoreShopDO shop = storeShopMapper.selectById(mallShopId);
        if (shop == null || Boolean.TRUE.equals(shop.getDeleted()) || !mallShopId.equals(shop.getId())
                || !StringUtils.hasText(shop.getName())) {
            throw forbidden();
        }
        return shop;
    }

    /**
     * 归一化并校验折扣/范围字段（向后兼容旧表单）：
     * 折扣券必填折扣率1-99；范围=指定商品时必填1-50个商品id；封顶额>=0；满减券忽略折扣率字段。
     * 内测 #009：门槛/面额金额改为按优惠方式分支——满减券必填，折扣券可留空（落库存 0）。
     */
    private void normalizeAndValidateDiscountFields(CouponBaseVO req) {
        Integer discountType = req.getDiscountType() == null ? DISCOUNT_TYPE_REDUCTION : req.getDiscountType();
        if (discountType != DISCOUNT_TYPE_REDUCTION && discountType != DISCOUNT_TYPE_DISCOUNT) throw forbidden();
        Integer scopeType = req.getScopeType() == null ? SCOPE_WHOLE_ORDER : req.getScopeType();
        if (scopeType != SCOPE_WHOLE_ORDER && scopeType != SCOPE_SPECIFIED_PRODUCT) throw forbidden();
        Integer maxDiscountFen = req.getMaxDiscountFen() == null ? 0 : req.getMaxDiscountFen();
        if (maxDiscountFen < 0) throw forbidden();

        // 内测 #009：门槛/面额按优惠方式分支；折扣券留空存 0（列 NOT NULL，展示层折扣券不显示金额）。
        java.math.BigDecimal least = req.getLeast();
        java.math.BigDecimal value = req.getValue();
        if (discountType == DISCOUNT_TYPE_REDUCTION) {
            if (least == null || least.signum() < 0) throw new ServiceException(403, "券模板校验失败：满减券需填写消费多少可用且不能为负");
            if (value == null || value.signum() < 0) throw new ServiceException(403, "券模板校验失败：满减券需填写优惠券金额且不能为负");
        } else {
            if ((least != null && least.signum() < 0) || (value != null && value.signum() < 0)) {
                throw new ServiceException(403, "券模板校验失败：门槛/面额金额不能为负");
            }
            if (least == null) least = java.math.BigDecimal.ZERO;
            if (value == null) value = java.math.BigDecimal.ZERO;
        }
        req.setLeast(least);
        req.setValue(value);

        List<Long> scopeProductIds = req.getScopeProductIds();
        if (scopeType == SCOPE_SPECIFIED_PRODUCT) {
            // 指定商品范围：1-50个不重复的正数商品id。
            if (scopeProductIds == null || scopeProductIds.isEmpty() || scopeProductIds.size() > MAX_SCOPE_PRODUCT_IDS) {
                throw new ServiceException(403, "券模板校验失败：指定商品需选择 1-50 个商品");
            }
            long validCount = scopeProductIds.stream().filter(id -> id != null && id > 0).distinct().count();
            if (validCount != scopeProductIds.size()) throw new ServiceException(403, "券模板校验失败：指定商品存在无效或重复的 id");
        } else {
            scopeProductIds = null;
        }

        Integer discountPercent = req.getDiscountPercent();
        if (discountType == DISCOUNT_TYPE_DISCOUNT) {
            // 内测 #009 已确认：折扣值必填，范围 0.1–9.9 折（即 1-99）。
            if (discountPercent == null || discountPercent < 1 || discountPercent > 99) {
                throw new ServiceException(403, "券模板校验失败：折扣券折扣率必填，范围为 0.1-9.9 折（1-99，50=半价）");
            }
        } else {
            // 满减券忽略折扣字段，兼容旧表单。
            discountPercent = 0;
        }

        req.setDiscountType(discountType);
        req.setDiscountPercent(discountPercent);
        req.setMaxDiscountFen(maxDiscountFen);
        req.setScopeType(scopeType);
        req.setScopeProductIds(scopeProductIds);
    }

    private void validateTemplateInput(String title, java.math.BigDecimal least, java.math.BigDecimal value,
                                       LocalDateTime startTime, LocalDateTime endTime,
                                       Integer distribute, Integer limit, Integer type, Integer isSwitch,
                                       Integer score) {
        // 2026-11-12：失败原因明示（此前统一 403 无提示，管理员无法定位；候选实测踩坑）。
        // 2026-11-13 内测 #009：门槛/面额改由 normalizeAndValidateDiscountFields 按优惠方式分支校验。
        if (!StringUtils.hasText(title)) throw new ServiceException(403, "券模板校验失败：名称缺失");
        if (startTime == null) throw new ServiceException(403, "券模板校验失败：开始时间缺失（JSON 日期格式需 yyyy-MM-dd'T'HH:mm:ss）");
        // 内测 #007：结束时间留空 = 券有效期长期有效；填写时仍须晚于开始时间。
        if (endTime != null && !endTime.isAfter(startTime)) throw new ServiceException(403, "券模板校验失败：结束时间必须晚于开始时间（解析结果 开始=" + startTime + " 结束=" + endTime + "）");
        // 内测 #007 已确认：发行数量 0 = 不限量。
        if (distribute == null || distribute < 0) throw new ServiceException(403, "券模板校验失败：发行数量缺失或为负（0=不限量）");
        if (limit == null || limit < 0) throw new ServiceException(403, "券模板校验失败：限领数量缺失或为负");
        if (type == null || (type != 0 && type != 1)) throw new ServiceException(403, "券模板校验失败：可用类型非法 type=" + type);
        if (isSwitch == null || (isSwitch != 0 && isSwitch != 1)) throw new ServiceException(403, "券模板校验失败：是否上架非法 isSwitch=" + isSwitch);
        if (!CouponReceivePolicy.isFreeScore(score)) throw new ServiceException(403, "券模板校验失败：兑换积分须为 0 或空");
    }

    private static RuntimeException forbidden() {
        return exception(GlobalErrorCodeConstants.FORBIDDEN);
    }
}
