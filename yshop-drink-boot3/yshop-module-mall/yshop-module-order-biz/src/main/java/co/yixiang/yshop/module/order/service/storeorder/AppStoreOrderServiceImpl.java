package co.yixiang.yshop.module.order.service.storeorder;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.NumberUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import co.yixiang.yshop.framework.common.constant.ShopConstants;
import co.yixiang.yshop.framework.common.enums.OrderInfoEnum;
import co.yixiang.yshop.framework.common.enums.PayIdEnum;
import co.yixiang.yshop.framework.common.enums.ShopCommonEnum;
import co.yixiang.yshop.framework.common.exception.ErrorCode;
import co.yixiang.yshop.framework.tenant.core.aop.TenantIgnore;
import co.yixiang.yshop.framework.tenant.core.context.TenantContextHolder;
import co.yixiang.yshop.module.coupon.dal.dataobject.couponuser.CouponUserDO;
import co.yixiang.yshop.module.coupon.service.couponuser.AppCouponUserService;
import co.yixiang.yshop.module.member.controller.app.user.vo.AppUserQueryVo;
import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.member.dal.dataobject.useraddress.UserAddressDO;
import co.yixiang.yshop.module.member.dal.dataobject.userbill.UserBillDO;
import co.yixiang.yshop.module.member.enums.BillDetailEnum;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.member.service.useraddress.AppUserAddressService;
import co.yixiang.yshop.module.member.service.userbill.UserBillService;
import co.yixiang.yshop.module.message.enums.WechatTempateEnum;
import co.yixiang.yshop.module.message.mq.producer.WeixinNoticeProducer;
import co.yixiang.yshop.module.message.redismq.msg.OrderMsg;
import co.yixiang.yshop.module.order.controller.app.order.param.AppOrderParam;
import co.yixiang.yshop.module.order.controller.app.order.param.AppPayParam;
import co.yixiang.yshop.module.order.controller.app.order.vo.AppStoreOrderQueryVo;
import co.yixiang.yshop.module.order.api.OrderDrinkCardPaymentApi;
import co.yixiang.yshop.module.order.convert.storeorder.StoreOrderConvert;
import co.yixiang.yshop.module.order.dal.dataobject.ordercreaterequest.AppOrderCreateRequestDO;
import co.yixiang.yshop.module.order.dal.dataobject.ordernumber.OrderNumberDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeordercartinfo.StoreOrderCartInfoDO;
import co.yixiang.yshop.module.order.dal.mysql.ordernumber.OrderNumberMapper;
import co.yixiang.yshop.module.order.dal.mysql.ordercreaterequest.AppOrderCreateRequestMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.WechatV3OrderPaymentMapper;
import co.yixiang.yshop.module.order.enums.AppFromEnum;
import co.yixiang.yshop.module.order.enums.OrderLogEnum;
import co.yixiang.yshop.module.order.enums.OrderStatusEnum;
import co.yixiang.yshop.module.order.enums.PayTypeEnum;
import co.yixiang.yshop.module.order.service.storeorder.dto.StatusDto;
import co.yixiang.yshop.module.order.service.storeordercartinfo.StoreOrderCartInfoService;
import co.yixiang.yshop.module.order.service.storeorderstatus.StoreOrderStatusService;
import co.yixiang.yshop.module.pay.dal.dataobject.merchantdetails.MerchantDetailsDO;
import co.yixiang.yshop.module.pay.service.merchantdetails.MerchantDetailsService;
import co.yixiang.yshop.module.pay.mq.message.PayNoticeMessage;
import co.yixiang.yshop.module.pay.v3.api.WechatPaymentFact;
import co.yixiang.yshop.module.pay.v3.api.WechatV3Gateway;
import co.yixiang.yshop.module.product.dal.dataobject.storeproduct.StoreProductDO;
import co.yixiang.yshop.module.product.dal.dataobject.storeproductattrvalue.StoreProductAttrValueDO;
import co.yixiang.yshop.module.product.service.storeproduct.AppStoreProductService;
import co.yixiang.yshop.module.product.service.storeproductattrvalue.StoreProductAttrValueService;
import co.yixiang.yshop.module.store.convert.storeshop.StoreShopConvert;
import co.yixiang.yshop.module.store.dal.dataobject.storeshop.StoreShopDO;
import co.yixiang.yshop.module.store.service.storeshop.AppStoreShopService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.egzosn.pay.spring.boot.core.PayServiceManager;
import com.egzosn.pay.spring.boot.core.bean.MerchantPayOrder;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBlockingDeque;
import org.redisson.api.RDelayedQueue;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Service;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.NoTransactionException;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.io.UnsupportedEncodingException;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.member.enums.ErrorCodeConstants.COUPON_NOT_CONDITION;
import static co.yixiang.yshop.module.member.enums.ErrorCodeConstants.USER_ADDRESS_NOT_EXISTS;
import static co.yixiang.yshop.module.member.enums.ErrorCodeConstants.USER_NOT_EXISTS;
import static co.yixiang.yshop.module.order.enums.ErrorCodeConstants.*;

/**
 * 订单 Service 实现类
 *
 * @author yshop
 */
@Slf4j
@Service
@Validated
public class AppStoreOrderServiceImpl extends ServiceImpl<StoreOrderMapper,StoreOrderDO> implements AppStoreOrderService {

    private static final BigDecimal MAX_ORDER_PRICE = new BigDecimal("999999.99");
    private static final long MAX_DRINK_CARD_TENTHS = 99_999_999L;
    private static final java.util.regex.Pattern CREATE_REQUEST_ID_PATTERN =
            java.util.regex.Pattern.compile("[A-Za-z0-9_-]{32,64}");

    @Resource
    private org.springframework.context.ApplicationEventPublisher paymentEvents; // [upstream] shared payment-success hook


    @Resource
    private StoreOrderMapper storeOrderMapper;
    @Resource
    private WechatV3OrderPaymentMapper wechatV3OrderPaymentMapper;
    @Resource
    private WechatV3Gateway wechatV3Gateway;
    @Autowired
    private ObjectProvider<WechatV3OrderPaymentService> wechatV3PaymentServiceProvider;
    @Resource
    private PlatformTransactionManager transactionManager;

    @Resource
    private AppOrderCreateRequestMapper orderCreateRequestMapper;

    // The owner currently operates on-premise only. Internal takein remains the compatibility value.
    @Value("${yshop.bar.order.takeout-enabled:false}")
    private boolean takeoutEnabled;

    @Value("${yshop.tenant.enable:true}")
    private Boolean tenantEnabled = Boolean.TRUE;

    @Resource
    private AppUserAddressService appUserAddressService;
    @Resource
    private MemberUserService userService;
    @Resource
    private AppStoreProductService appStoreProductService;
    @Resource
    private StoreOrderCartInfoService storeOrderCartInfoService;
    @Resource
    private StoreOrderStatusService storeOrderStatusService;
    @Resource
    private UserBillService billService;
    @Resource
    private PayServiceManager manager;
    @Resource
    private WeixinNoticeProducer weixinNoticeProducer;
    @Resource
    private RedissonClient redissonClient;
    @Resource
    private StoreProductAttrValueService storeProductAttrValueService;
    @Resource
    private AppStoreShopService appStoreShopService;
    @Resource
    private OrderNumberMapper orderNumberMapper;
    @Resource
    private AppCouponUserService appCouponUserService;
    @Resource
    private AsyncStoreOrderService asyncStoreOrderService;
    @Resource
    private MerchantDetailsService merchantDetailsService;
    @Resource
    private List<OrderDrinkCardPaymentApi> drinkCardPaymentApis;

    private static final String LOCK_KEY = "cart:check:stock:lock";
    private static final String STOCK_LOCK_KEY = "cart:do:stock:lock";




    /**
     * 订单信息
     *
     * @param unique 唯一值或者单号
     * @param uid    用户id
     * @return YxStoreOrderQueryVo
     */
    @Override
    public AppStoreOrderQueryVo getOrderInfo(String unique, Long uid) {
        LambdaQueryWrapper<StoreOrderDO> wrapper = new LambdaQueryWrapper<>();
        wrapper.and(
                i -> i.eq(StoreOrderDO::getOrderId, unique).or().eq(StoreOrderDO::getUnique, unique).or()
                        .eq(StoreOrderDO::getExtendOrderId, unique));
        if (uid != null) {
            wrapper.eq(StoreOrderDO::getUid, uid);
        }

        AppStoreOrderQueryVo appStoreOrderQueryVo = StoreOrderConvert.INSTANCE.convert1(storeOrderMapper.selectOne(wrapper));
        return appStoreOrderQueryVo;
    }


    /**
     * 创建订单
     *
     * @param uid 用户uid
     * @param param    param
     * @return YxStoreOrder
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.REPEATABLE_READ, rollbackFor = Exception.class)
    public Map<String, Object> createOrder(Long uid,  AppOrderParam param) {
        if (uid == null || uid <= 0 || param == null || param.getGettime() == null || param.getGettime() < 0
                || StrUtil.isBlank(param.getShopId()) || StrUtil.isBlank(param.getOrderType())
                || param.getProductId() == null || param.getNumber() == null || param.getSpec() == null
                || param.getProductId().isEmpty() || param.getProductId().size() != param.getNumber().size()
                || param.getProductId().size() != param.getSpec().size()) {
            throw exception(PARAM_ERROR);
        }
        NormalizedCreateIntent intent = normalizeCreateIntent(param);
        boolean drinkCardOrder = "DRINK_CARD".equals(intent.payAsset());
        String createIntentHash = hashCreateIntent(intent);
        String requestId = param.getRequestId();
        Long requestTenantId = null;
        if (requestId != null) {
            if (!isValidCreateRequestId(requestId)) {
                throw exception(PARAM_ERROR);
            }
            requestTenantId = resolveCreateTenantId();
            String previousOrderId = claimCreateRequest(uid, requestTenantId, requestId, createIntentHash);
            if (previousOrderId != null) {
                return createOrderResponse(previousOrderId, true);
            }
        }

        String orderType = intent.orderType();
        boolean takeOut = OrderLogEnum.ORDER_TAKE_OUT.getValue().equals(orderType);
        boolean deskOrder = OrderLogEnum.ORDER_TAKE_DESK.getValue().equals(orderType);
        // The commercial desk-order flow has no verified table binding in this edition.
        if (deskOrder) {
            throw exception(PARAM_ERROR);
        }
        if (drinkCardOrder && (!OrderLogEnum.ORDER_TAKE_IN.getValue().equals(orderType)
                || !"0".equals(intent.couponId()))) {
            throw exception(PARAM_ERROR);
        }

        long shopId = intent.shopId();
        StoreShopDO storeShopDO = appStoreShopService.getById(shopId);
        if (storeShopDO == null || !Objects.equals(storeShopDO.getStatus(), ShopCommonEnum.IS_STATUS_1.getValue())) {
            throw exception(PARAM_ERROR);
        }
        BigDecimal postagePrice = storeShopDO.getDeliveryPrice() == null ? BigDecimal.ZERO : storeShopDO.getDeliveryPrice();
        if (postagePrice.signum() < 0 || postagePrice.compareTo(MAX_ORDER_PRICE) > 0) {
            throw exception(PARAM_ERROR);
        }

        List<String> productIds = new ArrayList<>(intent.productIds());
        List<String> numbers = new ArrayList<>(intent.quantities());
        List<String> specs = new ArrayList<>(intent.specs());
        int totalNum = 0;
        BigDecimal sumPrice = BigDecimal.ZERO;
        long drinkCardTenthsPayable = 0L;
        // 券结算用订单行（商品id+行原价分），指定商品范围券按命中行计算优惠。
        List<CouponSettlementPolicy.CouponLine> couponLines = new ArrayList<>();

        // Preflight is helpful for readable stock errors; SQL conditional decrements remain authoritative.
        RLock stockCheckLock = redissonClient.getLock(LOCK_KEY);
        boolean stockCheckLocked = false;
        try {
            stockCheckLocked = stockCheckLock.tryLock();
            if (!stockCheckLocked) {
                throw exception(ORDER_GEN_FAIL);
            }
            for (int i = 0; i < productIds.size(); i++) {
                long productId = Long.parseLong(productIds.get(i));
                int quantity = Integer.parseInt(numbers.get(i));
                String sku = specs.get(i);

                StoreProductDO product = appStoreProductService.getById(productId);
                if (product == null || product.getShopId() == null || product.getShopId().longValue() != shopId
                        || !Objects.equals(product.getIsShow(), ShopCommonEnum.SHOW_1.getValue())) {
                    throw exception(INVALID_PRODUCT);
                }
                appStoreProductService.checkProductStock(uid, productId, quantity, sku);
                StoreProductAttrValueDO skuValue = storeProductAttrValueService.getOne(
                        Wrappers.<StoreProductAttrValueDO>lambdaQuery()
                                .eq(StoreProductAttrValueDO::getProductId, productId)
                                .eq(StoreProductAttrValueDO::getSku, sku));
                if (skuValue == null || skuValue.getPrice() == null || skuValue.getPrice().signum() < 0) {
                    throw exception(INVALID_PRODUCT);
                }
                if (drinkCardOrder) {
                    Integer skuDrinkCardPrice = skuValue.getDrinkCardPriceTenths();
                    if (skuDrinkCardPrice == null || skuDrinkCardPrice < 0) {
                        throw exception(INVALID_PRODUCT);
                    }
                    drinkCardTenthsPayable = Math.addExact(drinkCardTenthsPayable,
                            Math.multiplyExact((long) skuDrinkCardPrice, quantity));
                    if (drinkCardTenthsPayable > MAX_DRINK_CARD_TENTHS) {
                        throw exception(PARAM_ERROR);
                    }
                }
                totalNum = Math.addExact(totalNum, quantity);
                sumPrice = sumPrice.add(skuValue.getPrice().multiply(BigDecimal.valueOf(quantity)));
                couponLines.add(new CouponSettlementPolicy.CouponLine(productId,
                        Math.multiplyExact(CouponSettlementPolicy.toFen(skuValue.getPrice()), quantity)));
                if (sumPrice.compareTo(MAX_ORDER_PRICE) > 0) {
                    throw exception(PARAM_ERROR);
                }
            }
        } catch (ArithmeticException ex) {
            throw exception(PARAM_ERROR);
        } catch (co.yixiang.yshop.framework.common.exception.ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("[checkProductStock][执行异常]", ex);
            throw exception(new ErrorCode(999999, ex.getMessage()));
        } finally {
            if (stockCheckLocked) {
                stockCheckLock.unlock();
            }
        }

        UserAddressDO userAddress = null;
        if (takeOut) {
            long addressId = Long.parseLong(intent.addressId());
            userAddress = appUserAddressService.getById(addressId);
            if (userAddress == null || !uid.equals(userAddress.getUid())) {
                throw exception(USER_ADDRESS_NOT_EXISTS);
            }
        }

        ClaimedCoupon claimedCoupon = claimCoupon(uid, intent.couponId(), shopId, orderType, sumPrice, couponLines);
        BigDecimal couponPrice = claimedCoupon.discountAmount();
        BigDecimal deductionPrice = BigDecimal.ZERO;
        BigDecimal grossPrice = takeOut ? sumPrice.add(postagePrice) : sumPrice;
        BigDecimal payPrice = drinkCardOrder ? BigDecimal.ZERO
                : grossPrice.subtract(couponPrice).subtract(deductionPrice).max(BigDecimal.ZERO);
        if (payPrice.compareTo(MAX_ORDER_PRICE) > 0) {
            throw exception(PARAM_ERROR);
        }
        Long drinkCardShopId = drinkCardOrder ? resolveDrinkCardShopId(shopId, uid) : null;

        BigDecimal gainIntegral = this.getGainIntegral(productIds);
        StoreOrderDO storeOrder = new StoreOrderDO();
        String orderSn = IdUtil.getSnowflake(0, 0).nextIdStr();
        BigDecimal orderPostage = takeOut ? postagePrice : BigDecimal.ZERO;

        OrderNumberDO orderNumberDO = OrderNumberDO.builder().orderId(orderSn).build();
        orderNumberMapper.insert(orderNumberDO);

        LocalDateTime localDateTime = LocalDateTime.now();
        storeOrder.setGetTime(localDateTime.plusMinutes(param.getGettime()));
        storeOrder.setNumberId(orderNumberDO.getId());
        storeOrder.setShopId(storeShopDO.getId());
        storeOrder.setShopName(storeShopDO.getName());
        storeOrder.setUid(uid);
        storeOrder.setOrderId(orderSn);
        if (userAddress != null) {
            storeOrder.setRealName(userAddress.getRealName());
            storeOrder.setUserPhone(userAddress.getPhone());
            storeOrder.setUserAddress(StrUtil.nullToEmpty(userAddress.getAddress()) + " "
                    + StrUtil.nullToEmpty(userAddress.getDetail()));
        }
        storeOrder.setCartId("");
        storeOrder.setTotalNum(totalNum);
        storeOrder.setTotalPrice(sumPrice);
        storeOrder.setTotalPostage(orderPostage);
        storeOrder.setCouponId(Integer.parseInt(intent.couponId()));
        storeOrder.setCouponPrice(couponPrice);
        // 记录券优惠方式便于对账；未用券为 NULL。
        storeOrder.setDiscountType(claimedCoupon.discountType());
        storeOrder.setPayPrice(payPrice);
        storeOrder.setPayPostage(orderPostage);
        storeOrder.setDeductionPrice(deductionPrice);
        storeOrder.setPaid(OrderInfoEnum.PAY_STATUS_0.getValue());
        storeOrder.setPayType(intent.payType());
        storeOrder.setPayAsset(intent.payAsset());
        storeOrder.setDrinkCardTenthsPayable(drinkCardOrder ? drinkCardTenthsPayable : null);
        storeOrder.setDrinkCardShopId(drinkCardShopId);
        storeOrder.setUseIntegral(BigDecimal.ZERO);
        storeOrder.setBackIntegral(BigDecimal.ZERO);
        storeOrder.setGainIntegral(gainIntegral);
        storeOrder.setMark(intent.remark());
        storeOrder.setCost(BigDecimal.ZERO);
        storeOrder.setShippingType(OrderInfoEnum.SHIPPIING_TYPE_1.getValue());
        storeOrder.setOrderType(orderType);

        if (!this.save(storeOrder)) {
            throw exception(ORDER_GEN_FAIL);
        }

        if (requestId != null && !markCreateRequestCreated(uid, requestTenantId, requestId, createIntentHash, orderSn)) {
            throw exception(ORDER_CREATE_RETRY);
        }


        // 减库存加销量
        this.deStockIncSale(productIds,numbers,specs);


        //保存购物车商品信息，异步执行
        storeOrderCartInfoService.saveCartInfo(storeOrder.getId(), storeOrder.getOrderId(),productIds,numbers,specs);

        ////todo 桌面点餐功能 商业版本才有 官网地址：https://www.yixiang.co异步更新桌面信息



        //增加状态
        storeOrderStatusService.create(uid,storeOrder.getId(), OrderLogEnum.CREATE_ORDER.getValue(),
                OrderLogEnum.CREATE_ORDER.getDesc());

        //堂食点餐不需要
        if(!OrderLogEnum.ORDER_TAKE_DESK.getValue().equals(param.getOrderType())) {
            //加入延时队列，30分钟自动取消
            try {
                RBlockingDeque<Object> blockingDeque = redissonClient.getBlockingDeque(ShopConstants.REDIS_ORDER_OUTTIME_UNPAY_QUEUE );
                RDelayedQueue<Object> delayedQueue = redissonClient.getDelayedQueue(blockingDeque);
                delayedQueue.offer(OrderMsg.builder().orderId(orderSn).build(), ShopConstants.ORDER_OUTTIME_UNPAY, TimeUnit.MINUTES);
                String s = TimeUnit.SECONDS.toSeconds(ShopConstants.ORDER_OUTTIME_UNPAY) + "分钟";
                log.info("添加延时队列成功 ，延迟时间：" + s + "订单编号：" + orderSn);
            } catch (Exception e) {
                log.error("添加延时队列失败：{}",e.getMessage());
            }
        }

        return createOrderResponse(orderSn, requestId != null);
    }

    private long parsePositiveLong(String value) {
        try {
            long parsed = Long.parseLong(value);
            if (parsed <= 0) throw exception(PARAM_ERROR);
            return parsed;
        } catch (NumberFormatException ex) {
            throw exception(PARAM_ERROR);
        }
    }

    private int parsePositiveInt(String value) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed <= 0) throw exception(PARAM_ERROR);
            return parsed;
        } catch (NumberFormatException ex) {
            throw exception(PARAM_ERROR);
        }
    }

    private NormalizedCreateIntent normalizeCreateIntent(AppOrderParam param) {
        long shopId = parsePositiveLong(param.getShopId());
        String orderType = param.getOrderType();
        boolean takeOut = OrderLogEnum.ORDER_TAKE_OUT.getValue().equals(orderType);
        if (takeOut && !takeoutEnabled) throw exception(PARAM_ERROR);
        if (!takeOut && !OrderLogEnum.ORDER_TAKE_DESK.getValue().equals(orderType)
                && !OrderLogEnum.ORDER_TAKE_IN.getValue().equals(orderType)) {
            throw exception(PARAM_ERROR);
        }

        String addressId = null;
        if (takeOut) {
            if (StrUtil.isBlank(param.getAddressId())) {
                throw exception(SELECT_ADDRESS);
            }
            addressId = Long.toString(parsePositiveLong(param.getAddressId()));
        }

        String couponId = "0";
        if (StrUtil.isNotBlank(param.getCouponId()) && !"0".equals(param.getCouponId())) {
            try {
                int parsedCouponId = Integer.parseInt(param.getCouponId());
                if (parsedCouponId <= 0) {
                    throw exception(COUPON_NOT_CONDITION);
                }
                couponId = Integer.toString(parsedCouponId);
            } catch (NumberFormatException ex) {
                throw exception(COUPON_NOT_CONDITION);
            }
        }

        List<String> productIds = new ArrayList<>(param.getProductId().size());
        List<String> quantities = new ArrayList<>(param.getNumber().size());
        List<String> specs = new ArrayList<>(param.getSpec().size());
        for (int i = 0; i < param.getProductId().size(); i++) {
            productIds.add(Long.toString(parsePositiveLong(param.getProductId().get(i))));
            quantities.add(Integer.toString(parsePositiveInt(param.getNumber().get(i))));
            String rawSpec = param.getSpec().get(i);
            if (rawSpec == null) {
                throw exception(PARAM_ERROR);
            }
            specs.add(StrUtil.replace(rawSpec, "|", ","));
        }

        String payAsset = StrUtil.trimToNull(param.getPayAsset());
        if (payAsset == null || "CASH".equals(payAsset)) {
            payAsset = "CASH";
        } else if (!"DRINK_CARD".equals(payAsset)) {
            throw exception(PARAM_ERROR);
        }

        return new NormalizedCreateIntent(shopId, orderType, addressId, param.getGettime(), couponId,
                param.getPayType(), payAsset, StrUtil.nullToEmpty(param.getRemark()),
                List.copyOf(productIds), List.copyOf(quantities), List.copyOf(specs));
    }

    private boolean isValidCreateRequestId(String requestId) {
        return requestId != null && CREATE_REQUEST_ID_PATTERN.matcher(requestId).matches();
    }

    private Long resolveCreateTenantId() {
        Long currentTenantId = TenantContextHolder.getTenantId();
        if (Boolean.TRUE.equals(tenantEnabled)) {
            if (currentTenantId == null) {
                throw exception(PARAM_ERROR);
            }
            return currentTenantId;
        }
        return 0L;
    }

    private String hashCreateIntent(NormalizedCreateIntent intent) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            updateDigest(digest, Long.toString(intent.shopId()));
            updateDigest(digest, intent.orderType());
            updateDigest(digest, intent.addressId());
            updateDigest(digest, Integer.toString(intent.gettime()));
            updateDigest(digest, intent.couponId());
            updateDigest(digest, intent.payType());
            updateDigest(digest, intent.remark());
            updateDigest(digest, Integer.toString(intent.productIds().size()));
            for (int i = 0; i < intent.productIds().size(); i++) {
                updateDigest(digest, intent.productIds().get(i));
                updateDigest(digest, intent.quantities().get(i));
                updateDigest(digest, intent.specs().get(i));
            }
            // Preserve the established CASH hash exactly; only card intents gain a discriminator.
            if ("DRINK_CARD".equals(intent.payAsset())) {
                updateDigest(digest, "DRINK_CARD");
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private void updateDigest(MessageDigest digest, String value) {
        if (value == null) {
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(-1).array());
            return;
        }
        byte[] encoded = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(encoded.length).array());
        digest.update(encoded);
    }

    private String claimCreateRequest(Long uid, Long tenantId, String requestId, String intentHash) {
        try {
            return doClaimCreateRequest(uid, tenantId, requestId, intentHash);
        } catch (org.springframework.dao.ConcurrencyFailureException retryable) {
            // InnoDB may choose either duplicate contender as a deadlock victim.
            // Let the outer transaction roll back; only a fresh same-key request may retry.
            throw exception(ORDER_CREATE_RETRY);
        }
    }

    private String doClaimCreateRequest(Long uid, Long tenantId, String requestId, String intentHash) {
        AppOrderCreateRequestDO record = new AppOrderCreateRequestDO();
        record.setTenantId(tenantId);
        record.setUid(uid);
        record.setRequestId(requestId);
        record.setIntentHash(intentHash);
        try {
            if (orderCreateRequestMapper.insert(record) != 1) {
                throw exception(ORDER_GEN_FAIL);
            }
            return null;
        } catch (DuplicateKeyException duplicate) {
            if (isCurrentTransactionRollbackOnly()) {
                throw exception(ORDER_CREATE_RETRY);
            }
            AppOrderCreateRequestDO existing = findCreateRequestForUpdate(tenantId, uid, requestId);
            if (existing == null) {
                throw exception(ORDER_CREATE_RETRY);
            }
            if (!Objects.equals(existing.getIntentHash(), intentHash)) {
                throw exception(ORDER_CREATE_REQUEST_CONFLICT);
            }
            if (StrUtil.isBlank(existing.getOrderId())) {
                throw exception(ORDER_CREATE_RETRY);
            }
            return existing.getOrderId();
        }
    }

    private boolean isCurrentTransactionRollbackOnly() {
        try {
            return TransactionAspectSupport.currentTransactionStatus().isRollbackOnly();
        } catch (NoTransactionException ignored) {
            return false;
        }
    }

    private AppOrderCreateRequestDO findCreateRequestForUpdate(Long tenantId, Long uid, String requestId) {
        return orderCreateRequestMapper.selectOne(Wrappers.<AppOrderCreateRequestDO>lambdaQuery()
                .eq(AppOrderCreateRequestDO::getTenantId, tenantId)
                .eq(AppOrderCreateRequestDO::getUid, uid)
                .eq(AppOrderCreateRequestDO::getRequestId, requestId)
                .last("FOR UPDATE"));
    }

    private boolean markCreateRequestCreated(Long uid, Long tenantId, String requestId, String intentHash,
                                             String orderId) {
        return orderCreateRequestMapper.update(null, Wrappers.<AppOrderCreateRequestDO>lambdaUpdate()
                .set(AppOrderCreateRequestDO::getOrderId, orderId)
                .eq(AppOrderCreateRequestDO::getTenantId, tenantId)
                .eq(AppOrderCreateRequestDO::getUid, uid)
                .eq(AppOrderCreateRequestDO::getRequestId, requestId)
                .eq(AppOrderCreateRequestDO::getIntentHash, intentHash)
                .isNull(AppOrderCreateRequestDO::getOrderId)) == 1;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> getCreateStatus(Long uid, String requestId) {
        if (uid == null || uid <= 0 || !isValidCreateRequestId(requestId)) {
            throw exception(PARAM_ERROR);
        }
        Long tenantId = resolveCreateTenantId();
        AppOrderCreateRequestDO record = orderCreateRequestMapper.selectOne(
                Wrappers.<AppOrderCreateRequestDO>lambdaQuery()
                        .eq(AppOrderCreateRequestDO::getTenantId, tenantId)
                        .eq(AppOrderCreateRequestDO::getUid, uid)
                        .eq(AppOrderCreateRequestDO::getRequestId, requestId));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("creationConfirmationVersion", 1);
        result.put("drinkCardPaymentVersion", 1);
        if (record == null) {
            result.put("state", "NOT_FOUND");
            return result;
        }
        if (StrUtil.isBlank(record.getOrderId())) {
            throw exception(ORDER_CREATE_RETRY);
        }
        result.put("state", "CREATED");
        result.put("orderId", record.getOrderId());
        return result;
    }

    private Map<String, Object> createOrderResponse(String orderId, boolean confirmed) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("orderId", orderId);
        if (confirmed) {
            result.put("creationConfirmationVersion", 1);
        }
        return result;
    }

    private record NormalizedCreateIntent(long shopId, String orderType, String addressId, int gettime,
                                          String couponId, String payType, String payAsset, String remark,
                                          List<String> productIds, List<String> quantities, List<String> specs) {
    }

    /** 券结算结果：优惠额（元，2位小数）+ 优惠方式；未用券 = 0 元 + NULL。 */
    private record ClaimedCoupon(BigDecimal discountAmount, Integer discountType) {
    }

    private Long resolveDrinkCardShopId(Long mallShopId, Long uid) {
        if (drinkCardPaymentApis == null || drinkCardPaymentApis.size() != 1) {
            throw exception(PARAM_ERROR);
        }
        Long barShopId = drinkCardPaymentApis.get(0).resolveBarShopId(mallShopId, uid);
        if (barShopId == null || barShopId <= 0) {
            throw exception(PARAM_ERROR);
        }
        return barShopId;
    }

    private ClaimedCoupon claimCoupon(Long uid, String rawCouponId, long shopId, String orderType,
                                      BigDecimal sumPrice, List<CouponSettlementPolicy.CouponLine> couponLines) {
        if (StrUtil.isBlank(rawCouponId) || "0".equals(rawCouponId)) return new ClaimedCoupon(BigDecimal.ZERO, null);
        final int couponId;
        try {
            couponId = Integer.parseInt(rawCouponId);
        } catch (NumberFormatException ex) {
            throw exception(COUPON_NOT_CONDITION);
        }
        if (couponId <= 0 || uid > Integer.MAX_VALUE) throw exception(COUPON_NOT_CONDITION);

        CouponUserDO coupon = appCouponUserService.getById(couponId);
        LocalDateTime now = LocalDateTime.now();
        int expectedUseType = OrderLogEnum.ORDER_TAKE_OUT.getValue().equals(orderType) ? 2 : 1;
        boolean shopAllowed = coupon != null && StrUtil.isNotBlank(coupon.getShopId())
                && Arrays.stream(coupon.getShopId().split(","))
                .map(String::trim).anyMatch(value -> "0".equals(value) || Long.toString(shopId).equals(value));
        // 内测 #007：end_time 为 null = 券有效期长期有效，只校验开始时间。
        boolean timeAllowed = coupon != null && coupon.getStartTime() != null
                && !now.isBefore(coupon.getStartTime())
                && (coupon.getEndTime() == null || now.isBefore(coupon.getEndTime()));
        boolean useTypeAllowed = coupon != null && coupon.getType() != null
                && (coupon.getType() == 0 || coupon.getType() == expectedUseType);
        if (coupon == null || !Objects.equals(coupon.getUserId(), uid.intValue())
                || !Objects.equals(coupon.getStatus(), ShopCommonEnum.IS_STATUS_0.getValue())
                || !shopAllowed || !timeAllowed || !useTypeAllowed
                || coupon.getLeast() == null || coupon.getLeast().signum() < 0
                || coupon.getValue() == null || coupon.getValue().signum() < 0
                || coupon.getLeast().compareTo(sumPrice) > 0) {
            throw exception(COUPON_NOT_CONDITION);
        }
        // 适用范围：scope_type=1 需至少一行商品命中，未命中明确报错（未命中不核销券）。
        if (!CouponSettlementPolicy.isScopeApplicable(coupon, couponLines)) {
            throw exception(COUPON_SCOPE_NOT_MATCH);
        }
        // 优惠额全部整数分运算：折扣券按设计稿公式计算，满减券沿用现有金额口径；统一按封顶截断。
        final long discountFen;
        final Integer discountType;
        if (CouponSettlementPolicy.isDiscountCoupon(coupon)) {
            discountType = CouponSettlementPolicy.DISCOUNT_TYPE_DISCOUNT;
            discountFen = CouponSettlementPolicy.computeDiscountFen(coupon, sumPrice, couponLines);
        } else {
            discountType = CouponSettlementPolicy.DISCOUNT_TYPE_REDUCTION;
            discountFen = CouponSettlementPolicy.capDiscountFen(coupon,
                    CouponSettlementPolicy.toFen(coupon.getValue()));
        }

        // Claim only the exact still-valid coupon row we just checked. A concurrent order loses this update.
        // 内测 #007：长期券（end_time=null）用 isNull 定位且不加结束时间条件。
        UpdateWrapper<CouponUserDO> claim = Wrappers.update();
        claim.eq("id", couponId)
                .eq("user_id", uid.intValue())
                .eq("status", ShopCommonEnum.IS_STATUS_0.getValue())
                .eq("shop_id", coupon.getShopId())
                .eq("type", coupon.getType())
                .eq("least", coupon.getLeast())
                .eq("value", coupon.getValue())
                .eq("start_time", coupon.getStartTime())
                .le("start_time", now);
        if (coupon.getEndTime() == null) {
            claim.isNull("end_time");
        } else {
            claim.eq("end_time", coupon.getEndTime()).gt("end_time", now);
        }
        claim.set("status", ShopCommonEnum.IS_STATUS_1.getValue());
        if (!appCouponUserService.update(claim)) throw exception(COUPON_NOT_CONDITION);
        return new ClaimedCoupon(BigDecimal.valueOf(discountFen, 2), discountType);
    }

    /**
     * 第三方支付
     * @param uid  用户id
     * @param param 订单参数
     * @return
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    public Map<String, Object> pay(Long uid, AppPayParam param) {
        if (uid == null || uid <= 0 || param == null || StrUtil.isBlank(param.getUni())
                || StrUtil.isBlank(param.getPaytype())) throw exception(PARAM_ERROR);
        if (PayTypeEnum.WEIXIN.getValue().equals(param.getPaytype())) {
            if (!AppFromEnum.H5.getValue().equals(param.getFrom())
                    && !AppFromEnum.WECHAT.getValue().equals(param.getFrom())) throw exception(PARAM_ERROR);
        }
        StoreOrderDO lockedOrder = lockOwnedPaymentOrder(param.getUni(), uid);
        if (lockedOrder == null) throw exception(STORE_ORDER_NOT_EXISTS);
        if (isWechatV3Marked(lockedOrder)) throw exception(ORDER_STATUS_ERROR);
        String canonicalOrderId = lockedOrder.getOrderId();
        if (StrUtil.isBlank(canonicalOrderId)) throw exception(STORE_ORDER_NOT_EXISTS);
        BigDecimal price = lockedOrder.getPayPrice();
        if (price == null) throw exception(PARAM_ERROR);
        if (param.getConfirmedPayPrice() != null && param.getConfirmedPayPrice().compareTo(price) != 0) {
            throw exception(PARAM_ERROR);
        }
        PayTypeEnum payType = PayTypeEnum.toType(param.getPaytype());
        if (payType == null) throw exception(PARAM_ERROR);

        if (isDrinkCardOrder(lockedOrder)) {
            if (payType != PayTypeEnum.DRINK_CARD || price == null || price.signum() != 0
                    || lockedOrder.getDrinkCardTenthsPayable() == null
                    || lockedOrder.getDrinkCardTenthsPayable() < 0
                    || lockedOrder.getDrinkCardTenthsPayable() > MAX_DRINK_CARD_TENTHS
                    || lockedOrder.getDrinkCardShopId() == null || lockedOrder.getDrinkCardShopId() <= 0
                    || !Objects.equals(param.getConfirmedDrinkCardTenths(),
                    lockedOrder.getDrinkCardTenthsPayable())) {
                throw exception(PARAM_ERROR);
            }
            if (Objects.equals(lockedOrder.getPaid(), OrderInfoEnum.PAY_STATUS_1.getValue())) {
                if (PayTypeEnum.DRINK_CARD.getValue().equals(lockedOrder.getPayType())) {
                    return Map.of("status", "ok");
                }
                throw exception(ORDER_PAY_FINISH);
            }
            validatePendingPayment(lockedOrder);
            List<OrderDrinkCardPaymentApi> paymentApis = requireDrinkCardPaymentApis();
            long amount = lockedOrder.getDrinkCardTenthsPayable();
            if (amount == 0L) {
                Long currentBarShopId = paymentApis.get(0)
                        .resolveBarShopId(lockedOrder.getShopId(), uid);
                if (!Objects.equals(currentBarShopId, lockedOrder.getDrinkCardShopId())) {
                    throw exception(PARAM_ERROR);
                }
            } else {
                paymentApis.get(0).consume(lockedOrder.getShopId(), lockedOrder.getDrinkCardShopId(),
                        uid, amount, lockedOrder.getOrderId());
            }
            paySuccessAfterDrinkCardPayment(lockedOrder.getOrderId());
            return Map.of("status", "ok");
        }
        if (payType == PayTypeEnum.DRINK_CARD) {
            throw exception(PARAM_ERROR);
        }
        validatePendingPayment(lockedOrder);

        // Persist the selected external channel under the same order lock before
        // creating its gateway request. A late receipt for another channel must reconcile.
        if ((payType == PayTypeEnum.WEIXIN || payType == PayTypeEnum.ALI)
                && !Objects.equals(lockedOrder.getPayType(), payType.getValue())) {
            StoreOrderDO channel = new StoreOrderDO();
            channel.setPayType(payType.getValue());
            if (!this.update(channel, new LambdaQueryWrapper<StoreOrderDO>()
                    .eq(StoreOrderDO::getOrderId, canonicalOrderId))) throw exception(ORDER_STATUS_ERROR);
        }

        MemberUserDO memberUserDO = userService.getUser(uid);
        if (memberUserDO == null) throw exception(STORE_ORDER_NOT_EXISTS);
        Map<String, Object> map = new LinkedHashMap<>();
        String msg = "商品购买";
        String detailsId = "";
        switch (payType){
            case WEIXIN:
                if(AppFromEnum.H5.getValue().equals(param.getFrom())){
                    detailsId = PayIdEnum.WX_WECHAT.getValue();
                    //todo 如果启用微信H5支付充值 需要另外增加一个配置用于同步跳转页面 比如下面的增加了一个id=5的配置,微信支付公众号与H%配置是一样 基本
//                    if(orderInfo != null) {
//                        detailsId = "4";
//                    }else{
//                        detailsId = "5";
//                    }
                    MerchantPayOrder payOrder = new MerchantPayOrder(detailsId, "MWEB", msg,
                            msg, price, canonicalOrderId);

                    Map<String, Object> payOrderInfo = manager.getOrderInfo(payOrder);
                    MerchantDetailsDO merchantDetailsDO = merchantDetailsService.getMerchantDetails(detailsId);
                    String url = merchantDetailsDO.getReturnUrl();

                    String newUrl = "";
                    try {
                        newUrl =  String.format("%s%s", payOrderInfo.get("mweb_url"), "&redirect_url=" + URLEncoder.encode(url,"UTF-8"));
                    } catch (UnsupportedEncodingException e) {
                        log.error(e.getMessage());
                    }
                    map.put("data",newUrl);
                    map.put("trade_type","MWEB");
                } else if(AppFromEnum.WECHAT.getValue().equals(param.getFrom())){//微信公众号
//                    MerchantPayOrder payOrder = new MerchantPayOrder("4", "JSAPI", msg,
//                            msg, price, param.getUni());
                    MerchantPayOrder payOrder = new MerchantPayOrder(PayIdEnum.WX_WECHAT.getValue(), "JSAPI", msg,
                            msg, price, canonicalOrderId);
                    payOrder.setOpenid(memberUserDO.getOpenid());
                    map.put("data",manager.getOrderInfo(payOrder));
                    map.put("trade_type","W-JSAPI");
                } else {//微信小程序
                    MerchantPayOrder payOrder = new MerchantPayOrder(PayIdEnum.WX_MINIAPP.getValue(), "JSAPI", msg,
                            msg, price, canonicalOrderId);
                    payOrder.setOpenid(memberUserDO.getRoutineOpenid());
                    map.put("data",manager.getOrderInfo(payOrder));
                    map.put("trade_type","JSAPI");

                }
                break;
            case YUE:
                this.yuePay(canonicalOrderId, uid);
                map.put("status","ok");
                break;
            case ALI:
                //h5支付
                detailsId = PayIdEnum.ALI_H5.getValue();
                //todo 如果启用支付宝H5支付充值 需要另外增加一个配置用于同步跳转页面 比如下面的增加了一个id=6的配置
//                if(orderInfo != null) {
//                    detailsId = "1";
//                }else{
//                    detailsId = "6";
//                }
                MerchantPayOrder payOrder = new MerchantPayOrder(detailsId, "WAP", msg,
                        msg, price, canonicalOrderId);
                map.put("data",manager.toPay(payOrder));

            default:
        }
        return map;
    }

    /**
     * 余额支付
     *
     * @param orderId 订单号
     * @param uid     用户id
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    public void yuePay(String orderId, Long uid) {
        // [upstream] Serialize payment attempts before decrementing the member balance.
        if (uid == null || uid <= 0 || StrUtil.isBlank(orderId)) throw exception(PARAM_ERROR);
        StoreOrderDO lockedOrder = lockOwnedPaymentOrder(orderId, uid);
        if (lockedOrder == null) throw exception(STORE_ORDER_NOT_EXISTS);
        if (isDrinkCardOrder(lockedOrder)) throw exception(PARAM_ERROR);
        validatePendingPayment(lockedOrder);

        AppUserQueryVo userInfo = userService.getAppUser(uid);

        if (userInfo == null || userInfo.getNowMoney() == null
                || userInfo.getNowMoney().compareTo(lockedOrder.getPayPrice()) < 0) {
            throw exception(PAY_YUE_NOT);
        }

        userService.decPrice(uid, lockedOrder.getPayPrice());

        //支付成功后处理
        this.paySuccess(lockedOrder.getOrderId(), PayTypeEnum.YUE.getValue());
    }


    /**
     * 支付成功后操作
     *
     * @param orderId 订单号
     * @param payType 支付方式
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    @TenantIgnore
    public void paySuccess(String orderId, String payType) {
        if (!PayTypeEnum.CASH.getValue().equals(payType) && !PayTypeEnum.YUE.getValue().equals(payType)) {
            throw exception(PARAM_ERROR);
        }
        paySuccessInternal(orderId, payType, false, null, false);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    @TenantIgnore
    public void paySuccessNotice(PayNoticeMessage notice) {
        if (notice == null || !isExternalPayType(notice.getPayType())
                || notice.getPaidAmountFen() == null || notice.getPaidAmountFen() <= 0
                || !"CNY".equals(notice.getCurrency())
                || StrUtil.isBlank(notice.getTransactionId())
                || StrUtil.isBlank(notice.getMerchantId()) || StrUtil.isBlank(notice.getAppId())) {
            throw exception(PARAM_ERROR);
        }
        if (wechatV3Enabled() && wechatV3OrderPaymentMapper.getByOrder(notice.getOrderId()) != null) {
            throw exception(ORDER_STATUS_ERROR);
        }
        paySuccessInternal(notice.getOrderId(), notice.getPayType(), false, notice, false);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    @TenantIgnore
    public void paySuccessNoticeV3(String orderId, WechatPaymentFact fact) {
        if (StrUtil.isBlank(orderId) || fact == null || !"SUCCESS".equals(fact.tradeState())
                || StrUtil.isBlank(fact.outTradeNo()) || StrUtil.isBlank(fact.transactionId())
                || StrUtil.isBlank(fact.appId()) || StrUtil.isBlank(fact.mchId())
                || fact.amountTotalFen() == null || fact.amountTotalFen() <= 0
                || !"CNY".equals(fact.currency())) throw exception(PARAM_ERROR);
        var payment = wechatV3OrderPaymentMapper.getByOrder(orderId);
        if (payment == null || !"PAID".equals(payment.getStatus())
                || !Objects.equals(payment.getOutTradeNo(), fact.outTradeNo())
                || !Objects.equals(payment.getTransactionId(), fact.transactionId())
                || !Objects.equals(payment.getAppId(), fact.appId())
                || !Objects.equals(payment.getMchId(), fact.mchId())
                || payment.getAmountFen() == null || !Objects.equals(payment.getAmountFen(), fact.amountTotalFen())
                || !"CNY".equals(payment.getCurrency())) throw exception(ORDER_STATUS_ERROR);
        PayNoticeMessage notice = new PayNoticeMessage();
        notice.setOrderId(orderId);
        notice.setPayType(PayTypeEnum.WEIXIN.getValue());
        notice.setPaidAmountFen(fact.amountTotalFen());
        notice.setCurrency(fact.currency());
        notice.setTransactionId(fact.transactionId());
        notice.setMerchantId(fact.mchId());
        notice.setAppId(fact.appId());
        paySuccessInternal(orderId, PayTypeEnum.WEIXIN.getValue(), false, notice, true);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    public boolean prepareRefundFreeze(String orderId, long requestedFen, boolean finalRefund) {
        if (StrUtil.isBlank(orderId) || requestedFen < 0) throw exception(PARAM_ERROR);
        StoreOrderDO order = lockPaymentOrder(orderId);
        if (order == null || !Objects.equals(order.getPaid(), OrderInfoEnum.PAY_STATUS_1.getValue())
                || !Objects.equals(order.getIsSystemDel(), ShopCommonEnum.DELETE_0.getValue())
                || !Objects.equals(order.getRefundStatus(), OrderInfoEnum.REFUND_STATUS_0.getValue())
                && !Objects.equals(order.getRefundStatus(), OrderInfoEnum.REFUND_STATUS_3.getValue())) {
            throw exception(ORDER_STATUS_ERROR);
        }
        long orderFen = exactOrderFen(order.getPayPrice());
        if (requestedFen > orderFen) throw exception(ORDER_PRICE_ERROR);

        order.setRefundStatus(OrderInfoEnum.REFUND_STATUS_1.getValue());
        order.setRefundPrice(BigDecimal.valueOf(requestedFen, 2)); // 退款中阶段展示本次申请金额；完成后按累计值覆盖
        // 权益（优惠券/库存）只在累计退完（finalRefund）时预检并回收；部分退款不提前放回库存或返券。
        if (finalRefund && !canRestoreCouponAndStock(order)) {
            if (storeOrderMapper.updateById(order) != 1) throw exception(ORDER_STATUS_ERROR);
            return false;
        }
        if (storeOrderMapper.updateById(order) != 1) throw exception(ORDER_STATUS_ERROR);
        return true;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    public void completeRefundOrder(String orderId, long thisFen, boolean finalRefund) {
        if (StrUtil.isBlank(orderId) || thisFen < 0) throw exception(PARAM_ERROR);
        StoreOrderDO order = lockPaymentOrder(orderId);
        if (order == null || !Objects.equals(order.getPaid(), OrderInfoEnum.PAY_STATUS_1.getValue())
                || !Objects.equals(order.getRefundStatus(), OrderInfoEnum.REFUND_STATUS_1.getValue())
                || order.getPayPrice() == null) throw exception(ORDER_STATUS_ERROR);
        long totalFen = exactOrderFen(order.getPayPrice());
        long alreadyFen = order.getRefundedFen() == null ? 0L : order.getRefundedFen();

        if (finalRefund) {
            if (!canRestoreCouponAndStock(order)) throw exception(ORDER_STATUS_ERROR);

            if (order.getCouponId() != null && order.getCouponId() > 0) {
                CouponUserDO coupon = appCouponUserService.getOne(Wrappers.<CouponUserDO>lambdaQuery()
                        .eq(CouponUserDO::getId, order.getCouponId())
                        .eq(CouponUserDO::getUserId, order.getUid())
                        .eq(CouponUserDO::getStatus, ShopCommonEnum.IS_STATUS_1.getValue())
                        .last("FOR UPDATE"));
                if (coupon == null) throw exception(ORDER_STATUS_ERROR);
                coupon.setStatus(ShopCommonEnum.IS_STATUS_0.getValue());
                if (!appCouponUserService.updateById(coupon)) throw exception(ORDER_STATUS_ERROR);
            }

            LambdaQueryWrapper<StoreOrderCartInfoDO> lines = new LambdaQueryWrapper<StoreOrderCartInfoDO>()
                    .eq(StoreOrderCartInfoDO::getOid, order.getId());
            for (StoreOrderCartInfoDO line : storeOrderCartInfoService.list(lines)) {
                String sku = StrUtil.replace(line.getSpec(), "|", ",");
                appStoreProductService.incProductStock(line.getNumber(), line.getProductId(), sku, 0L, null);
            }

            order.setRefundStatus(OrderInfoEnum.REFUND_STATUS_2.getValue());
            order.setRefundPrice(order.getPayPrice());
            order.setRefundedFen(totalFen);
            order.setRefundReasonTime(LocalDateTime.now());
            if (storeOrderMapper.updateById(order) != 1) throw exception(ORDER_STATUS_ERROR);
            storeOrderStatusService.create(order.getUid(), order.getId(),
                    OrderLogEnum.REFUND_ORDER_SUCCESS.getValue(), "整单退款成功");
        } else {
            // 部分退款：只记账与标记，不回收优惠券、积分或库存。
            long updatedFen = Math.min(totalFen, alreadyFen + thisFen);
            order.setRefundStatus(OrderInfoEnum.REFUND_STATUS_3.getValue());
            order.setRefundedFen(updatedFen);
            order.setRefundPrice(BigDecimal.valueOf(updatedFen, 2));
            order.setRefundReasonTime(LocalDateTime.now());
            if (storeOrderMapper.updateById(order) != 1) throw exception(ORDER_STATUS_ERROR);
            storeOrderStatusService.create(order.getUid(), order.getId(),
                    OrderLogEnum.REFUND_ORDER_SUCCESS.getValue(),
                    "部分退款成功 ¥" + BigDecimal.valueOf(thisFen, 2).toPlainString()
                            + "，累计 ¥" + BigDecimal.valueOf(updatedFen, 2).toPlainString());
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    @TenantIgnore
    public void releaseRefundOrder(String orderId) {
        if (StrUtil.isBlank(orderId)) throw exception(PARAM_ERROR);
        StoreOrderDO order = lockPaymentOrder(orderId);
        if (order == null || !Objects.equals(order.getPaid(), OrderInfoEnum.PAY_STATUS_1.getValue())
                || !Objects.equals(order.getRefundStatus(), OrderInfoEnum.REFUND_STATUS_1.getValue())) {
            throw exception(ORDER_STATUS_ERROR);
        }
        long refundedFen = order.getRefundedFen() == null ? 0L : order.getRefundedFen();
        int backStatus = refundedFen > 0
                ? OrderInfoEnum.REFUND_STATUS_3.getValue()
                : OrderInfoEnum.REFUND_STATUS_0.getValue();
        LambdaUpdateWrapper<StoreOrderDO> release = Wrappers.<StoreOrderDO>lambdaUpdate()
                .set(StoreOrderDO::getRefundStatus, backStatus)
                .set(StoreOrderDO::getRefundPrice, refundedFen > 0 ? BigDecimal.valueOf(refundedFen, 2) : null)
                .eq(StoreOrderDO::getId, order.getId())
                .eq(StoreOrderDO::getRefundStatus, OrderInfoEnum.REFUND_STATUS_1.getValue());
        if (storeOrderMapper.update(null, release) != 1) throw exception(ORDER_STATUS_ERROR);
    }

    @Override
    public boolean canRestoreCouponAndStock(StoreOrderDO order) {
        if (order.getCouponId() != null && order.getCouponId() > 0) {
            CouponUserDO coupon = appCouponUserService.getOne(Wrappers.<CouponUserDO>lambdaQuery()
                    .eq(CouponUserDO::getId, order.getCouponId())
                    .eq(CouponUserDO::getUserId, order.getUid())
                    .eq(CouponUserDO::getStatus, ShopCommonEnum.IS_STATUS_1.getValue())
                    .last("FOR UPDATE"));
            if (coupon == null) return false;
        }
        LambdaQueryWrapper<StoreOrderCartInfoDO> lines = new LambdaQueryWrapper<StoreOrderCartInfoDO>()
                .eq(StoreOrderCartInfoDO::getOid, order.getId());
        for (StoreOrderCartInfoDO line : storeOrderCartInfoService.list(lines)) {
            if (line.getNumber() == null || line.getNumber() <= 0 || line.getProductId() == null
                    || appStoreProductService.getById(line.getProductId()) == null) return false;
            String sku = StrUtil.replace(line.getSpec(), "|", ",");
            if (StrUtil.isNotBlank(sku) && storeProductAttrValueService.getOne(Wrappers.<StoreProductAttrValueDO>lambdaQuery()
                    .eq(StoreProductAttrValueDO::getProductId, line.getProductId())
                    .eq(StoreProductAttrValueDO::getSku, sku)) == null) return false;
        }
        return true;
    }

    private long exactOrderFen(BigDecimal amount) {
        try {
            if (amount == null || amount.signum() < 0) throw exception(ORDER_PRICE_ERROR);
            return amount.movePointRight(2).longValueExact();
        } catch (ArithmeticException invalid) {
            throw exception(ORDER_PRICE_ERROR);
        }
    }

    private void paySuccessAfterDrinkCardPayment(String orderId) {
        paySuccessInternal(orderId, PayTypeEnum.DRINK_CARD.getValue(), true, null, false);
    }

    private static boolean isExternalPayType(String payType) {
        return PayTypeEnum.WEIXIN.getValue().equals(payType) || PayTypeEnum.ALI.getValue().equals(payType);
    }

    private void validateReceiptAmount(PayNoticeMessage notice, BigDecimal expectedAmount) {
        if (notice == null) return;
        try {
            if (expectedAmount == null || expectedAmount.signum() < 0
                    || expectedAmount.movePointRight(2).longValueExact() != notice.getPaidAmountFen()) {
                throw exception(ORDER_STATUS_ERROR);
            }
        } catch (ArithmeticException invalidAmount) {
            throw exception(ORDER_STATUS_ERROR);
        }
    }

    private void paySuccessInternal(String orderId, String payType, boolean authorizedDrinkCardPayment,
                                    PayNoticeMessage receipt, boolean authorizedWechatV3Payment) {
        if (StrUtil.isBlank(orderId)) throw exception(PARAM_ERROR);
        StoreOrderDO lockedOrder = lockPaymentOrder(orderId);
        if (isWechatV3Marked(lockedOrder) && !authorizedWechatV3Payment) throw exception(ORDER_STATUS_ERROR);
        if (!authorizedDrinkCardPayment && PayTypeEnum.DRINK_CARD.getValue().equals(payType)
                && (lockedOrder == null || !isDrinkCardOrder(lockedOrder))) {
            throw exception(ORDER_STATUS_ERROR);
        }
        if (lockedOrder != null && isDrinkCardOrder(lockedOrder)
                && (!authorizedDrinkCardPayment || !PayTypeEnum.DRINK_CARD.getValue().equals(payType))) {
            throw exception(ORDER_STATUS_ERROR);
        }
        if (authorizedDrinkCardPayment && (lockedOrder == null || !isDrinkCardOrder(lockedOrder)
                || !PayTypeEnum.DRINK_CARD.getValue().equals(payType))) {
            throw exception(ORDER_STATUS_ERROR);
        }

        // Legacy recharge callbacks must serialize on the bill before crediting a wallet.
        UserBillDO userBillDO = billService.getOne(new LambdaQueryWrapper<UserBillDO>()
                .eq(UserBillDO::getExtendField, orderId).last("FOR UPDATE"));
        if (userBillDO != null) {
            if (lockedOrder != null) throw exception(ORDER_STATUS_ERROR);
            validateReceiptAmount(receipt, userBillDO.getNumber());
            if (Objects.equals(userBillDO.getStatus(), ShopCommonEnum.IS_STATUS_1.getValue())) return;
            if (!Objects.equals(userBillDO.getStatus(), ShopCommonEnum.IS_STATUS_0.getValue())
                    || !BillDetailEnum.TYPE_1.getValue().equals(userBillDO.getType())
                    || userBillDO.getUid() == null || userBillDO.getUid() <= 0
                    || userBillDO.getNumber() == null || userBillDO.getNumber().signum() <= 0
                    || userService.getById(userBillDO.getUid()) == null) {
                throw exception(ORDER_STATUS_ERROR);
            }
            if (!billService.update(Wrappers.<UserBillDO>lambdaUpdate()
                    .set(UserBillDO::getStatus, ShopCommonEnum.IS_STATUS_1.getValue())
                    .eq(UserBillDO::getId, userBillDO.getId())
                    .eq(UserBillDO::getStatus, ShopCommonEnum.IS_STATUS_0.getValue()))) {
                throw exception(ORDER_STATUS_ERROR);
            }
            userService.incMoney(userBillDO.getUid(), userBillDO.getNumber());
            return;
        }

        if (lockedOrder == null) {
            // Do not acknowledge a late paid callback for a cancelled/missing order.
            // The consumer must retain this failure for reconciliation.
            throw exception(STORE_ORDER_NOT_EXISTS);
        }
        validateReceiptAmount(receipt, lockedOrder.getPayPrice());
        if (receipt != null && !Objects.equals(payType, lockedOrder.getPayType())) {
            throw exception(ORDER_STATUS_ERROR);
        }
        AppStoreOrderQueryVo orderInfo = getOrderInfo(orderId, null);
        if (orderInfo == null) {
            throw exception(STORE_ORDER_NOT_EXISTS);
        }

        // [upstream] Duplicate success notices must not repeat purchase counts or bills.
        if (lockedOrder != null && OrderInfoEnum.PAY_STATUS_1.getValue().equals(lockedOrder.getPaid())) {
            publishPaymentSuccess(orderId, payType);
            return;
        }

        validatePendingPayment(lockedOrder);
        //更新订单状态
        LambdaQueryWrapper<StoreOrderDO> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(StoreOrderDO::getOrderId, orderId);
        StoreOrderDO storeOrder = new StoreOrderDO();
        storeOrder.setPaid(OrderInfoEnum.PAY_STATUS_1.getValue());
        storeOrder.setPayType(payType);
        storeOrder.setPayTime(LocalDateTime.now());

        if (!this.update(storeOrder, wrapper)) throw exception(ORDER_STATUS_ERROR);

        //增加用户购买次数
        userService.incPayCount(orderInfo.getUid());
        //增加状态
        storeOrderStatusService.create(orderInfo.getUid(),orderInfo.getId(), OrderLogEnum.PAY_ORDER_SUCCESS.getValue(),
                OrderLogEnum.PAY_ORDER_SUCCESS.getDesc());


        MemberUserDO userInfo = userService.getUser(orderInfo.getUid());
        //增加流水
        String payTypeMsg = PayTypeEnum.WEIXIN.getDesc();
        if (PayTypeEnum.YUE.getValue().equals(payType)) {
            payTypeMsg = PayTypeEnum.YUE.getDesc();
        }else if (PayTypeEnum.ALI.getValue().equals(payType)) {
            payTypeMsg = PayTypeEnum.ALI.getDesc();
        }else if(PayTypeEnum.CASH.getValue().equals(payType)){
            payTypeMsg = PayTypeEnum.CASH.getDesc();
        }
        if (!isDrinkCardOrder(lockedOrder)) {
            billService.expend(userInfo.getId(), "购买商品",
                    BillDetailEnum.CATEGORY_1.getValue(),
                    BillDetailEnum.TYPE_3.getValue(),
                    orderInfo.getPayPrice().doubleValue(), userInfo.getNowMoney().doubleValue(),
                    payTypeMsg + orderInfo.getPayPrice() + "元购买商品");
        }



        //发送消息队列进行推送消息,堂食不需要
        if(!OrderLogEnum.ORDER_TAKE_DESK.getValue().equals(orderInfo.getOrderType()) &&
                AppFromEnum.ROUNTINE.getValue().equals(userInfo.getLoginType())){
            List<StoreOrderCartInfoDO> storeOrderCartInfoDOList = storeOrderCartInfoService
                    .list(new LambdaQueryWrapper<StoreOrderCartInfoDO>()
                    .eq(StoreOrderCartInfoDO::getOid,orderInfo.getId()));
            List<String> names = storeOrderCartInfoDOList.stream().map(StoreOrderCartInfoDO::getTitle)
                    .collect(Collectors.toList());
            String productName = StrUtil.join(",",names);
            weixinNoticeProducer.sendNoticeMessage(orderInfo.getUid(),WechatTempateEnum.PAY_SUCCESS.getValue(),
                    WechatTempateEnum.SUBSCRIBE.getValue(),orderInfo.getOrderId(),
                    "","","","",orderInfo.getId(),orderInfo.getNumberId(),
                    productName,orderInfo.getShopName());
        }

        // [upstream] Covers callback, balance payment and cashier confirmation alike.
        publishPaymentSuccess(orderId, payType);
    }

    private List<OrderDrinkCardPaymentApi> requireDrinkCardPaymentApis() {
        if (drinkCardPaymentApis == null || drinkCardPaymentApis.size() != 1) {
            throw exception(PARAM_ERROR);
        }
        return drinkCardPaymentApis;
    }

    private boolean isDrinkCardOrder(StoreOrderDO order) {
        return order != null && "DRINK_CARD".equals(order.getPayAsset());
    }

    private boolean isWechatV3Marked(StoreOrderDO order) {
        return order != null && order.getOutTradeNo() != null && order.getOutTradeNo().startsWith("WV3:");
    }

    private boolean wechatV3Enabled() {
        return wechatV3Gateway != null && wechatV3Gateway.isEnabled();
    }

    private StoreOrderDO lockPaymentOrder(String orderId) {
        // #021：已取消的订单对所有支付/回调/超时路径视为不存在（与历史硬删单语义一致），
        // 仅对客展示（getOrderInfo/orderList）可见。
        return storeOrderMapper.selectOne(new LambdaQueryWrapper<StoreOrderDO>()
                .eq(StoreOrderDO::getOrderId, orderId)
                .eq(StoreOrderDO::getCancelStatus, OrderInfoEnum.CANCEL_STATUS_0.getValue())
                .last("FOR UPDATE"));
    }

    private StoreOrderDO lockOwnedPaymentOrder(String orderKey, Long uid) {
        StoreOrderDO order = storeOrderMapper.selectOne(new LambdaQueryWrapper<StoreOrderDO>()
                .and(wrapper -> wrapper.eq(StoreOrderDO::getOrderId, orderKey)
                        .or().eq(StoreOrderDO::getUnique, orderKey)
                        .or().eq(StoreOrderDO::getExtendOrderId, orderKey))
                .eq(StoreOrderDO::getUid, uid)
                .eq(StoreOrderDO::getCancelStatus, OrderInfoEnum.CANCEL_STATUS_0.getValue())
                .last("FOR UPDATE"));
        return order != null && uid.equals(order.getUid()) ? order : null;
    }

    private void validatePendingPayment(StoreOrderDO order) {
        if (Objects.equals(order.getPaid(), OrderInfoEnum.PAY_STATUS_1.getValue())) {
            throw exception(ORDER_PAY_FINISH);
        }
        if (!Objects.equals(order.getPaid(), OrderInfoEnum.PAY_STATUS_0.getValue())
                || !Objects.equals(order.getStatus(), OrderInfoEnum.STATUS_0.getValue())
                || !Objects.equals(order.getRefundStatus(), OrderInfoEnum.REFUND_STATUS_0.getValue())
                || !Objects.equals(order.getIsSystemDel(), ShopCommonEnum.DELETE_0.getValue())) {
            throw exception(ORDER_STATUS_ERROR);
        }
        // #021：已取消订单不可再进入任何待支付操作（正常情况下锁查询已过滤，这里兜底；null 视为历史正常行）
        if (order.getCancelStatus() != null
                && !Objects.equals(order.getCancelStatus(), OrderInfoEnum.CANCEL_STATUS_0.getValue())) {
            throw exception(ORDER_STATUS_ERROR);
        }
        if (order.getPayPrice() == null || order.getPayPrice().signum() < 0) {
            throw exception(PARAM_ERROR);
        }
    }

    private void publishPaymentSuccess(String orderId, String payType) {
        var message = new co.yixiang.yshop.module.pay.mq.message.PayNoticeMessage();
        message.setOrderId(orderId);
        message.setPayType(payType);
        paymentEvents.publishEvent(message);
    }

    /**
     * 减库存增加销量
     *
     * @param productIds 商品id
     * @param numbers 商品数量
     * @param specs 商品规格
     */
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    public void deStockIncSale(List<String> productIds,List<String> numbers,List<String> specs) {
        log.info("========减库存增加销量start=========");
        if (productIds == null || numbers == null || specs == null || productIds.isEmpty()
                || productIds.size() != numbers.size() || productIds.size() != specs.size()) {
            throw exception(PARAM_ERROR);
        }

        RLock lock = redissonClient.getLock(STOCK_LOCK_KEY);
        boolean locked = false;
        try {
            locked = lock.tryLock();
            if (!locked) throw exception(ORDER_GEN_FAIL);
            for (int i = 0; i < productIds.size(); i++) {
                int quantity = parsePositiveInt(numbers.get(i));
                long productId = parsePositiveLong(productIds.get(i));
                String sku = specs.get(i);
                if (sku == null) throw exception(PARAM_ERROR);
                appStoreProductService.decProductStock(quantity, productId,
                        StrUtil.replace(sku, "|", ","), 0L, "");
            }
        } catch (co.yixiang.yshop.framework.common.exception.ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("[deStockIncSale][执行异常]", ex);
            throw exception(new ErrorCode(999999, ex.getMessage()));
        } finally {
            if (locked) {
                lock.unlock();
            }
        }
    }


    /**
     * 订单列表
     *
     * @param uid   用户id
     * @param type  OrderStatusEnum
     * @param page  page
     * @param limit limit
     * @return list
     */
    @Override
    public List<AppStoreOrderQueryVo> orderList(Long uid, int type, int page, int limit) {
        LambdaQueryWrapper<StoreOrderDO> wrapper = new LambdaQueryWrapper<>();
        if (uid != null) {
            wrapper.eq(StoreOrderDO::getUid, uid);
        }
        wrapper.eq(StoreOrderDO::getIsSystemDel,ShopCommonEnum.DELETE_0.getValue()).orderByDesc(StoreOrderDO::getId);
       // wrapper.eq(StoreOrderDO::getPaid, OrderInfoEnum.PAY_STATUS_1.getValue())
                //.eq(StoreOrderDO::getRefundStatus, OrderInfoEnum.REFUND_STATUS_0.getValue())
                //.eq(StoreOrderDO::getStatus, OrderInfoEnum.STATUS_0.getValue())
               // .orderByDesc(StoreOrderDO::getId);
        switch (OrderStatusEnum.toType(type)) {
            case STATUS__1:
                break;
            //未支付（#021：已取消的订单不计入待支付 tab）
            case STATUS_0:
                wrapper.eq(StoreOrderDO::getPaid, OrderInfoEnum.PAY_STATUS_0.getValue())
                        .eq(StoreOrderDO::getRefundStatus, OrderInfoEnum.REFUND_STATUS_0.getValue())
                        .eq(StoreOrderDO::getStatus, OrderInfoEnum.STATUS_0.getValue())
                        .eq(StoreOrderDO::getCancelStatus, OrderInfoEnum.CANCEL_STATUS_0.getValue());
                break;
            //已经支付
            case STATUS_1:
                wrapper.eq(StoreOrderDO::getPaid, OrderInfoEnum.PAY_STATUS_1.getValue())
                        .eq(StoreOrderDO::getRefundStatus, OrderInfoEnum.REFUND_STATUS_0.getValue())
                        .eq(StoreOrderDO::getStatus, OrderInfoEnum.STATUS_0.getValue());
                break;
            //待收货
            case STATUS_2:
                wrapper.eq(StoreOrderDO::getPaid, OrderInfoEnum.PAY_STATUS_1.getValue())
                        .eq(StoreOrderDO::getRefundStatus, OrderInfoEnum.REFUND_STATUS_0.getValue())
                        .eq(StoreOrderDO::getStatus, OrderInfoEnum.STATUS_1.getValue());
                break;
//            //待评价
//            case STATUS_3:
//                wrapper.eq(StoreOrderDO::getPaid, OrderInfoEnum.PAY_STATUS_1.getValue())
//                        .eq(StoreOrderDO::getRefundStatus, OrderInfoEnum.REFUND_STATUS_0.getValue())
//                        .eq(StoreOrderDO::getStatus, OrderInfoEnum.STATUS_2.getValue());
//                break;
            //已完成
            case STATUS_4:
                wrapper.eq(StoreOrderDO::getPaid, OrderInfoEnum.PAY_STATUS_1.getValue())
                        .eq(StoreOrderDO::getRefundStatus, OrderInfoEnum.REFUND_STATUS_0.getValue())
                        .ge(StoreOrderDO::getStatus, OrderInfoEnum.STATUS_2.getValue());
                break;
            //退款
            case STATUS_MINUS_3:
                String[] strs = {"1", "2"};
                wrapper.in(StoreOrderDO::getRefundStatus, Arrays.asList(strs));
                break;
            default:
        }

        Page<StoreOrderDO> pageModel = new Page<>(page, limit);
        IPage<StoreOrderDO> pageList = storeOrderMapper.selectPage(pageModel, wrapper);
        List<AppStoreOrderQueryVo> list = StoreOrderConvert.INSTANCE.convertList01(pageList.getRecords());

        return list.stream().map(this::handleOrder).collect(Collectors.toList());

    }


    /**
     * 处理订单返回的状态
     *
     * @param order order
     * @return YxStoreOrderQueryVo
     */
    @Override
    public AppStoreOrderQueryVo handleOrder(AppStoreOrderQueryVo order) {
        LambdaQueryWrapper<StoreOrderCartInfoDO> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(StoreOrderCartInfoDO::getOid, order.getId());
        List<StoreOrderCartInfoDO> cartInfos = storeOrderCartInfoService.list(wrapper);

        order.setCartInfo(cartInfos);

        StoreShopDO storeShopDO = appStoreShopService.getById(order.getShopId());
        order.setShop(StoreShopConvert.INSTANCE.convert02(storeShopDO));

        long count = storeOrderMapper.selectCount(new LambdaQueryWrapper<StoreOrderDO>()
                .eq(StoreOrderDO::getShopId,order.getShopId())
                .lt(StoreOrderDO::getCreateTime,order.getCreateTime())
                .eq(StoreOrderDO::getPaid, OrderInfoEnum.PAY_STATUS_1.getValue())
                .eq(StoreOrderDO::getRefundStatus, OrderInfoEnum.REFUND_STATUS_0.getValue())
                .eq(StoreOrderDO::getStatus, OrderInfoEnum.STATUS_0.getValue()));
        order.setPreNum(count);


        StatusDto statusDTO = new StatusDto();
        if (OrderStatusEnum.STATUS_0.getValue().equals(order.getPaid())) {
            //计算未支付到自动取消订 时间
            int offset = Integer.valueOf(String.valueOf(ShopConstants.ORDER_OUTTIME_UNPAY));
            //Date time = DateUtil.offsetMinute(order.getCreateTime()., offset);
            statusDTO.setYClass("nobuy");
            //statusDTO.setMsg(StrUtil.format("请在{}前完成支付", DateUtil.formatDateTime(time)));
            statusDTO.setType("0");
            statusDTO.setTitle("未支付");
        } else if (OrderInfoEnum.REFUND_STATUS_1.getValue().equals(order.getRefundStatus())) {
            statusDTO.setYClass("state-sqtk");
            statusDTO.setMsg("商家审核中,请耐心等待");
            statusDTO.setType("-1");
            statusDTO.setTitle("申请退款中");
        } else if (OrderInfoEnum.REFUND_STATUS_2.getValue().equals(order.getRefundStatus())) {
            statusDTO.setYClass("state-sqtk");
            statusDTO.setMsg("已为您退款,感谢您的支持");
            statusDTO.setType("-2");
            statusDTO.setTitle("已退款");
        } else if (OrderInfoEnum.STATUS_0.getValue().equals(order.getStatus())) {
            // 拼团 todo
            if (order.getPinkId() > 0) {
            } else {
                statusDTO.setYClass("state-nfh");
                statusDTO.setMsg("商家未发货,请耐心等待");
                statusDTO.setType("1");
                statusDTO.setTitle("制作中");
            }

        } else if (OrderInfoEnum.STATUS_1.getValue().equals(order.getStatus())) {
            if(OrderLogEnum.ORDER_TAKE_OUT.getValue().equals(order.getOrderType())){
                statusDTO.setTitle("配送中");
            }else{
                statusDTO.setTitle("待取餐");
            }
            statusDTO.setYClass("state-ysh");
            statusDTO.setMsg("服务商已发货");
            statusDTO.setType("2");

        } else if (OrderInfoEnum.STATUS_2.getValue().equals(order.getStatus())) {
            if(OrderLogEnum.ORDER_TAKE_OUT.getValue().equals(order.getOrderType())){
                statusDTO.setTitle("已收货");
            }else{
                statusDTO.setTitle("已取餐");
            }
            statusDTO.setYClass("state-ypj");
            statusDTO.setMsg("已收货,快去评价一下吧");
            statusDTO.setType("3");
        } else if (OrderInfoEnum.STATUS_3.getValue().equals(order.getStatus())) {
            statusDTO.setYClass("state-ytk");
            statusDTO.setMsg("交易完成,感谢您的支持");
            statusDTO.setType("4");
            statusDTO.setTitle("交易完成");
        }

        if (PayTypeEnum.DRINK_CARD.getValue().equals(order.getPayType())) {
            statusDTO.setPayType(PayTypeEnum.DRINK_CARD.getDesc());
        } else if (PayTypeEnum.WEIXIN.getValue().equals(order.getPayType())) {
            statusDTO.setPayType("微信支付");
        } else if (PayTypeEnum.YUE.getValue().equals(order.getPayType())) {
            statusDTO.setPayType("余额支付");
        } else if (PayTypeEnum.ALI.getValue().equals(order.getPayType())) {
            statusDTO.setPayType("支付宝支付");
        }else {
            statusDTO.setPayType("积分支付");
        }

        order.setStatusDto(statusDTO);


        return order;
    }


    /**
     * 订单确认收货
     *
     * @param orderId 单号
     * @param uid     uid
     */
    @Override
    public void takeOrder(String orderId, Long uid) {
        requiredTransaction().executeWithoutResult(status -> {
            StoreOrderDO locked = lockOwnedPaymentOrder(orderId, uid);
            if (locked == null) {
                throw exception(STORE_ORDER_NOT_EXISTS);
            }
            if (OrderInfoEnum.PAY_STATUS_0.getValue().equals(locked.getPaid())) {
                throw exception(ORDER_STATUS_ERROR);
            }
            if (OrderInfoEnum.STATUS_3.getValue().equals(locked.getStatus())) {
                throw exception(ORDER_STATUS_FINISH);
            }

            AppStoreOrderQueryVo order = StoreOrderConvert.INSTANCE.convert1(locked);
            order = handleOrder(order);

            StoreOrderDO completedOrder = new StoreOrderDO();
            completedOrder.setStatus(OrderInfoEnum.STATUS_3.getValue());
            int updated = storeOrderMapper.update(completedOrder, new LambdaUpdateWrapper<StoreOrderDO>()
                    .eq(StoreOrderDO::getId, locked.getId())
                    .eq(StoreOrderDO::getUid, uid)
                    .eq(StoreOrderDO::getPaid, locked.getPaid())
                    .eq(StoreOrderDO::getStatus, locked.getStatus()));
            if (updated != 1) {
                StoreOrderDO current = storeOrderMapper.selectById(locked.getId());
                if (current != null && OrderInfoEnum.STATUS_3.getValue().equals(current.getStatus())) {
                    throw exception(ORDER_STATUS_FINISH);
                }
                throw exception(ORDER_STATUS_ERROR);
            }

            // Keep completion, its status row, and the integral reward in one transaction.
            storeOrderStatusService.create(order.getUid(), order.getId(),
                    OrderLogEnum.TAKE_ORDER_DELIVERY.getValue(), OrderLogEnum.TAKE_ORDER_DELIVERY.getDesc());
            this.gainUserIntegral(order);

            //分销计算 todo
        });
    }

    /**
     * 申请退款
     *
     * @param explain 退款备注
     * @param Img     图片
     * @param text    理由
     * @param orderId 订单号
     * @param uid     uid
     */
    @Override
    public void orderApplyRefund(String explain, String Img, String text, String orderId, Long uid) {
        if (uid == null || uid <= 0 || StrUtil.isBlank(orderId)) {
            throw exception(PARAM_ERROR);
        }
        AppStoreOrderQueryVo order = this.getOrderInfo(orderId, uid);
        if (ObjectUtil.isNull(order)) {
            throw exception(STORE_ORDER_NOT_EXISTS);
        }
        if (OrderInfoEnum.REFUND_STATUS_2.getValue().equals(order.getRefundStatus())) {
            throw exception(ORDER_REFUNDED);
        }
        if (!OrderInfoEnum.PAY_STATUS_1.getValue().equals(order.getPaid())) {
            throw exception(ORDER_STATUS_ERROR);
        }
        if (OrderInfoEnum.REFUND_STATUS_1.getValue().equals(order.getRefundStatus())) {
            throw exception(ORDER_REFUNDING);
        }


        StoreOrderDO storeOrder = new StoreOrderDO();
        storeOrder.setRefundStatus(OrderInfoEnum.REFUND_STATUS_1.getValue());
        storeOrder.setRefundReasonTime(LocalDateTime.now());
        storeOrder.setRefundReasonWapExplain(explain);
        storeOrder.setRefundReasonWapImg(Img);
        storeOrder.setRefundReasonWap(text);
        storeOrder.setId(order.getId());
        this.updateById(storeOrder);

        //增加状态
        storeOrderStatusService.create(order.getUid(),order.getId(),
                OrderLogEnum.REFUND_ORDER_APPLY.getValue(),
                "用户申请退款，原因：" + text);

        //todo 消息推送

    }



    /**
     * 删除订单
     *
     * @param orderId 单号
     * @param uid     uid
     */
    @Override
    public void removeOrder(String orderId, Long uid) {
        AppStoreOrderQueryVo order = this.getOrderInfo(orderId,  uid);
        if (order == null) {
            throw exception(STORE_ORDER_NOT_EXISTS);
        }
        order = handleOrder(order);
        if (!OrderInfoEnum.STATUS_3.getValue().equals(order.getStatus())) {
            throw exception(ORDER_NOT_DELETE);
        }

        this.removeById(order.getId());

        //增加状态
        storeOrderStatusService.create(uid,order.getId(),
                OrderLogEnum.REMOVE_ORDER.getValue(),
                OrderLogEnum.REMOVE_ORDER.getDesc());
    }

    /**
     * 未付款取消订单
     *
     * @param orderId 订单号
     * @param uid     用户id
     */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED, rollbackFor = Exception.class)
    public void cancelOrder(String orderId, Long uid) {
        if (StrUtil.isBlank(orderId) || (uid != null && uid <= 0)) {
            throw exception(PARAM_ERROR);
        }
        Boolean routedToV3 = requiredTransaction().execute(status -> {
            StoreOrderDO locked = uid == null ? lockPaymentOrder(orderId) : lockOwnedPaymentOrder(orderId, uid);
            if (locked == null) {
                if (uid == null) return false; // repeated timeout for an already cancelled order
                throw exception(STORE_ORDER_NOT_EXISTS);
            }
            if (Objects.equals(locked.getPaid(), OrderInfoEnum.PAY_STATUS_1.getValue())) {
                if (uid == null) return false; // a paid order reaching its old timeout must not restock
                throw exception(ORDER_NOT_CANCEL);
            }
            boolean persistentV3 = isWechatV3Marked(locked)
                    || wechatV3OrderPaymentMapper.getByOrder(orderId) != null;
            if (persistentV3) return true;
            cancelPendingOrderLocked(locked, uid);
            return false;
        });
        if (Boolean.TRUE.equals(routedToV3)) {
            // The transaction above releases the order lock before any gateway query or close call.
            wechatV3PaymentServiceProvider.getObject().cancelPendingOrder(orderId, uid);
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    public void cancelOrderAfterWechatV3Closed(String orderId, Long uid) {
        if (StrUtil.isBlank(orderId) || (uid != null && uid <= 0)) throw exception(PARAM_ERROR);
        StoreOrderDO locked = uid == null ? lockPaymentOrder(orderId) : lockOwnedPaymentOrder(orderId, uid);
        if (locked == null) {
            if (uid == null) return; // duplicate authoritative CLOSED result after the row was removed
            throw exception(STORE_ORDER_NOT_EXISTS);
        }
        if (!isWechatV3Marked(locked) || Objects.equals(locked.getPaid(), OrderInfoEnum.PAY_STATUS_1.getValue())) {
            throw exception(ORDER_NOT_CANCEL);
        }
        var payment = wechatV3OrderPaymentMapper.lockByOrder(orderId);
        if (payment == null || !"CLOSED".equals(payment.getStatus())
                || !Objects.equals(locked.getOutTradeNo(), "WV3:" + payment.getOutTradeNo())) {
            throw exception(ORDER_STATUS_ERROR);
        }
        cancelPendingOrderLocked(locked, uid);
    }

    private void cancelPendingOrderLocked(StoreOrderDO locked, Long uid) {
        validatePendingPayment(locked);
        AppStoreOrderQueryVo order = this.getOrderInfo(locked.getOrderId(), uid);
        if (order == null) throw exception(STORE_ORDER_NOT_EXISTS);
        this.regressionStock(order);
        this.regressionCoupon(order, 0);
        // #021 软取消：不再删单，保留行用于对客展示「已取消」；markCancelled 带 paid=0 守卫防误杀已支付单。
        if (storeOrderMapper.markCancelled(locked.getId()) != 1) throw exception(ORDER_NOT_CANCEL);
    }

    private TransactionTemplate requiredTransaction() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        return tx;
    }


    /**
     * 退回积分
     *
     * @param order 订单
     */
    private void regressionIntegral(AppStoreOrderQueryVo order, Integer type) {
        if (OrderInfoEnum.PAY_STATUS_1.getValue().equals(order.getPaid())
                || OrderStatusEnum.STATUS_MINUS_2.getValue().equals(order.getStatus())) {
            return;
        }

        if (order.getPayIntegral().compareTo(BigDecimal.ZERO) > 0) {
            order.setUseIntegral(order.getPayIntegral());
        }
        if (order.getUseIntegral().compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        if (!OrderStatusEnum.STATUS_MINUS_2.getValue().equals(order.getStatus())
                && !OrderInfoEnum.REFUND_STATUS_2.getValue().equals(order.getRefundStatus())
                && order.getBackIntegral().compareTo(BigDecimal.ZERO) > 0) {
            return;
        }

        requiredTransaction().executeWithoutResult(status -> {
            MemberUserDO yxUser = userService.getById(order.getUid());
            if (yxUser == null) {
                throw exception(USER_NOT_EXISTS);
            }
            Boolean updated = userService.update(Wrappers.<MemberUserDO>lambdaUpdate()
                    .setSql("integral = integral + {0}", order.getUseIntegral())
                    .eq(MemberUserDO::getId, yxUser.getId()));
            if (!Boolean.TRUE.equals(updated)) {
                throw exception(USER_NOT_EXISTS);
            }

            MemberUserDO updatedUser = userService.getById(yxUser.getId());
            if (updatedUser == null) {
                throw exception(USER_NOT_EXISTS);
            }

            // Update the refund marker before writing the bill; a missing order must roll back the points.
            StoreOrderDO storeOrder = new StoreOrderDO();
            storeOrder.setBackIntegral(order.getUseIntegral());
            storeOrder.setId(order.getId());
            if (!this.updateById(storeOrder)) {
                throw exception(STORE_ORDER_NOT_EXISTS);
            }

            //增加流水
            billService.income(updatedUser.getId(), "积分回退", BillDetailEnum.CATEGORY_2.getValue(),
                    BillDetailEnum.TYPE_8.getValue(),
                    order.getUseIntegral().doubleValue(),
                    updatedUser.getIntegral().doubleValue(),
                    "购买商品失败,回退积分" + order.getUseIntegral(), order.getId().toString());
        });
    }

    /**
     * 退回优惠券
     *
     * @param order 订单 todo
     */
    private void regressionCoupon(AppStoreOrderQueryVo order, Integer type) {
        if (OrderInfoEnum.PAY_STATUS_1.getValue().equals(order.getPaid())
                || OrderStatusEnum.STATUS_MINUS_2.getValue().equals(order.getStatus())) {
            return;
        }

        if (order.getCouponId() != null && order.getCouponId() > 0) {

            CouponUserDO couponUser = appCouponUserService
                    .getOne(Wrappers.<CouponUserDO>lambdaQuery()
                            .eq(CouponUserDO::getId, order.getCouponId())
                            .eq(CouponUserDO::getStatus, ShopCommonEnum.IS_STATUS_1.getValue())
                            .eq(CouponUserDO::getUserId, order.getUid()));

            if (ObjectUtil.isNotNull(couponUser)) {
                couponUser.setStatus(ShopCommonEnum.IS_STATUS_0.getValue());
                appCouponUserService.updateById(couponUser);
            }
        }
    }

    /**
     * 退回库存
     *
     * @param order 订单
     */
    private void regressionStock(AppStoreOrderQueryVo order) {
        if (OrderInfoEnum.PAY_STATUS_1.getValue().equals(order.getPaid())
                || OrderStatusEnum.STATUS_MINUS_2.getValue().equals(order.getStatus())) {
            return;
        }

        LambdaQueryWrapper<StoreOrderCartInfoDO> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(StoreOrderCartInfoDO::getOid, order.getId());

        List<StoreOrderCartInfoDO> cartInfoList = storeOrderCartInfoService.list(wrapper);
        for (StoreOrderCartInfoDO cartInfo : cartInfoList) {
            String newSku = StrUtil.replace(cartInfo.getSpec(),"|",",");
            appStoreProductService.incProductStock(cartInfo.getNumber(), cartInfo.getProductId()
                    ,newSku, 0L, null);
        }
    }
    

    /**
     * 奖励积分
     *
     * @param order 订单
     */
    private void gainUserIntegral(AppStoreOrderQueryVo order) {
        if (order.getGainIntegral().compareTo(BigDecimal.ZERO) > 0) {
            requiredTransaction().executeWithoutResult(status -> {
                MemberUserDO user = userService.getUser(order.getUid());
                if (user == null) {
                    throw exception(USER_NOT_EXISTS);
                }
                Boolean updated = userService.update(Wrappers.<MemberUserDO>lambdaUpdate()
                        .setSql("integral = integral + {0}", order.getGainIntegral())
                        .eq(MemberUserDO::getId, user.getId()));
                if (!Boolean.TRUE.equals(updated)) {
                    throw exception(USER_NOT_EXISTS);
                }

                MemberUserDO updatedUser = userService.getUser(user.getId());
                if (updatedUser == null) {
                    throw exception(USER_NOT_EXISTS);
                }
                //增加流水
                billService.income(updatedUser.getId(), "购买商品赠送积分", BillDetailEnum.CATEGORY_2.getValue(),
                        BillDetailEnum.TYPE_9.getValue(),
                        order.getGainIntegral().doubleValue(),
                        updatedUser.getIntegral().doubleValue(),
                        "购买商品赠送" + order.getGainIntegral() + "积分", order.getId().toString());
            });
        }
    }



    /**
     * 计算奖励的积分
     *
     * @param productIds
     * @return double
     */
    private BigDecimal getGainIntegral(List<String> productIds) {
        BigDecimal gainIntegral = BigDecimal.ZERO;
        for (int i = 0;i < productIds.size();i++){
            StoreProductDO storeProductDO = appStoreProductService.getById(productIds.get(i));
            // 商品不存在或未配置赠送积分时按 0 处理（候选实测：giveIntegral 为 NULL 的商品下单 NPE 500）
            if (storeProductDO == null || storeProductDO.getGiveIntegral() == null
                    || storeProductDO.getGiveIntegral().intValue() == 0) {
                continue;
            }
            gainIntegral = NumberUtil.add(gainIntegral, storeProductDO.getGiveIntegral());
        }
        return gainIntegral;
    }













}
