package co.yixiang.yshop.module.member.service.user;

import co.yixiang.yshop.framework.common.enums.ShopCommonEnum;
import co.yixiang.yshop.module.member.enums.BillDetailEnum;
import co.yixiang.yshop.module.member.service.userbill.UserBillService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.util.*;
import co.yixiang.yshop.module.member.controller.admin.user.vo.*;
import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.framework.common.pojo.PageResult;

import co.yixiang.yshop.module.member.convert.user.UserConvert;
import co.yixiang.yshop.module.member.dal.mysql.user.MemberUserMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST;
import static co.yixiang.yshop.module.member.enums.ErrorCodeConstants.*;

/**
 * 用户 Service 实现类
 *
 * @author yshop
 */
@Service
@Validated
public class UserServiceImpl implements UserService {

    @Resource
    private MemberUserMapper userMapper;
    @Resource
    private UserBillService userBillService;

    @Override
    public Long createUser(UserCreateReqVO createReqVO) {
        // 插入
        MemberUserDO user = UserConvert.INSTANCE.convert(createReqVO);
        userMapper.insert(user);
        // 返回
        return user.getId();
    }

    @Override
    public void updateUser(UserUpdateReqVO updateReqVO) {
        // 校验存在
        validateUserExists(updateReqVO.getId());
        // 更新
        MemberUserDO updateObj = UserConvert.INSTANCE.convert(updateReqVO);
        userMapper.updateById(updateObj);
    }

    /**
     * 更新金额与积分
     *
     * @param updateReqVO 更新信息
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateMony(UserUpdateMoneyReqVO updateReqVO){
        if (updateReqVO == null || updateReqVO.getId() == null) {
            throw exception(BAD_REQUEST);
        }
        BigDecimal requestedMoney = parseNonNegativeAmount(updateReqVO.getMoney());
        BigDecimal requestedIntegral = parseNonNegativeAmount(updateReqVO.getIntegral());
        boolean addMoney = isIncrease(updateReqVO.getPtype());
        boolean addIntegral = isIncrease(updateReqVO.getItype());

        // Lock the current row before calculating deltas. This serializes adjustments
        // for one member and prevents a stale snapshot from overwriting status/balances.
        MemberUserDO memberUserDO = userMapper.selectOne(new LambdaQueryWrapper<MemberUserDO>()
                .eq(MemberUserDO::getId, updateReqVO.getId()).last("LIMIT 1 FOR UPDATE"));
        if (memberUserDO == null) {
            throw exception(USER_NOT_EXISTS);
        }
        BigDecimal currentMoney = zeroIfNull(memberUserDO.getNowMoney());
        BigDecimal currentIntegral = zeroIfNull(memberUserDO.getIntegral());
        BigDecimal newMoney = apply(currentMoney, requestedMoney, addMoney);
        BigDecimal newIntegral = apply(currentIntegral, requestedIntegral, addIntegral);
        BigDecimal actualMoneyDelta = actualDelta(currentMoney, newMoney, requestedMoney, addMoney);
        BigDecimal actualIntegralDelta = actualDelta(currentIntegral, newIntegral, requestedIntegral, addIntegral);

        MemberUserDO update = new MemberUserDO();
        update.setId(memberUserDO.getId());
        update.setNowMoney(newMoney);
        update.setIntegral(newIntegral);
        int updatedRows = userMapper.updateById(update);
        if (updatedRows == 0 && userMapper.selectOne(new LambdaQueryWrapper<MemberUserDO>()
                .eq(MemberUserDO::getId, memberUserDO.getId()).last("LIMIT 1 FOR UPDATE")) == null) {
            throw exception(USER_NOT_EXISTS);
        }

        String mark;
        if (addMoney) {
            mark = "系统增加了" + actualMoneyDelta.toPlainString() + "余额";
            userBillService.income(memberUserDO.getId(), "系统增加余额", BillDetailEnum.CATEGORY_1.getValue(),
                    BillDetailEnum.TYPE_6.getValue(), actualMoneyDelta.doubleValue(), newMoney.doubleValue(), mark, "");
        } else {
            mark = "系统扣除了" + actualMoneyDelta.toPlainString() + "余额";
            userBillService.expend(memberUserDO.getId(), "系统减少余额", BillDetailEnum.CATEGORY_1.getValue(),
                    BillDetailEnum.TYPE_7.getValue(), actualMoneyDelta.doubleValue(), newMoney.doubleValue(), mark);
        }
        if (addIntegral) {
            mark = "系统增加了" + actualIntegralDelta.toPlainString() + "积分";
            userBillService.income(memberUserDO.getId(), "系统增加积分", BillDetailEnum.CATEGORY_2.getValue(),
                    BillDetailEnum.TYPE_6.getValue(), actualIntegralDelta.doubleValue(), newIntegral.doubleValue(), mark, "");
        } else {
            mark = "系统扣除了" + actualIntegralDelta.toPlainString() + "积分";
            userBillService.expend(memberUserDO.getId(), "系统减少积分", BillDetailEnum.CATEGORY_2.getValue(),
                    BillDetailEnum.TYPE_7.getValue(), actualIntegralDelta.doubleValue(), newIntegral.doubleValue(), mark);
        }

    }

    private static BigDecimal parseNonNegativeAmount(String value) {
        if (value == null || value.isBlank()) throw exception(BAD_REQUEST);
        try {
            BigDecimal amount = new BigDecimal(value).setScale(2, RoundingMode.UNNECESSARY);
            if (amount.signum() < 0) throw exception(BAD_REQUEST);
            return amount;
        } catch (NumberFormatException | ArithmeticException e) {
            throw exception(BAD_REQUEST);
        }
    }

    private static boolean isIncrease(Integer type) {
        if (Objects.equals(type, ShopCommonEnum.ADD_1.getValue())) return true;
        // Zero is retained for the existing admin request contract; ADD_2 is the enum value.
        if (Objects.equals(type, ShopCommonEnum.ADD_2.getValue()) || Objects.equals(type, 0)) return false;
        throw exception(BAD_REQUEST);
    }

    private static BigDecimal apply(BigDecimal current, BigDecimal amount, boolean add) {
        if (add) return current.add(amount);
        return current.subtract(amount).max(BigDecimal.ZERO);
    }

    private static BigDecimal actualDelta(BigDecimal current, BigDecimal next, BigDecimal requested, boolean add) {
        return add ? requested : current.subtract(next).max(BigDecimal.ZERO);
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(2) : value;
    }


    @Override
    public void deleteUser(Long id) {
        // 校验存在
        validateUserExists(id);
        // 删除
        userMapper.deleteById(id);
    }

    private void validateUserExists(Long id) {
        if (userMapper.selectById(id) == null) {
            throw exception(USER_NOT_EXISTS);
        }
    }

    @Override
    public MemberUserDO getUser(Long id) {
        return userMapper.selectById(id);
    }

    @Override
    public List<MemberUserDO> getUserList(Collection<Long> ids) {
        return userMapper.selectBatchIds(ids);
    }

    @Override
    public PageResult<MemberUserDO> getUserPage(UserPageReqVO pageReqVO) {
        return userMapper.selectPage(pageReqVO);
    }

    @Override
    public List<MemberUserDO> getUserList(UserExportReqVO exportReqVO) {
        return userMapper.selectList(exportReqVO);
    }

}
