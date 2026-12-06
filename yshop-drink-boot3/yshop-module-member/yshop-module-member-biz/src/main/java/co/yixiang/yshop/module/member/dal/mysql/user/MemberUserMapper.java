package co.yixiang.yshop.module.member.dal.mysql.user;

import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.mybatis.core.mapper.BaseMapperX;
import co.yixiang.yshop.framework.mybatis.core.query.LambdaQueryWrapperX;
import co.yixiang.yshop.module.member.controller.admin.user.vo.UserExportReqVO;
import co.yixiang.yshop.module.member.controller.admin.user.vo.UserPageReqVO;
import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.framework.common.enums.CommonStatusEnum;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableFieldInfo;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.util.List;

/**
 * 会员 User Mapper
 *
 * @author yshop
 */
@Mapper
public interface MemberUserMapper extends BaseMapperX<MemberUserDO> {

    default MemberUserDO selectByMobileForUpdate(String mobile) {
        return selectOne(new LambdaQueryWrapper<MemberUserDO>()
                .select(MemberUserDO.class, MemberUserMapper::includeLegacyClaimMetadata)
                .eq(MemberUserDO::getMobile, mobile)
                .last("FOR UPDATE"));
    }

    default MemberUserDO selectByIdForUpdate(Long id) {
        return selectOne(new LambdaQueryWrapper<MemberUserDO>()
                .select(MemberUserDO.class, MemberUserMapper::includeLegacyClaimMetadata)
                .eq(MemberUserDO::getId, id)
                .last("FOR UPDATE"));
    }

    /** Claim authentication must inspect migration metadata; normal entity queries omit it. */
    private static boolean includeLegacyClaimMetadata(TableFieldInfo field) {
        return field.isSelect() || "legacySource".equals(field.getProperty())
                || "legacyMemberId".equals(field.getProperty())
                || "legacyImportBatch".equals(field.getProperty());
    }

    default MemberUserDO selectByRoutineOpenidForUpdate(String routineOpenid) {
        return selectOne(new LambdaQueryWrapper<MemberUserDO>()
                .eq(MemberUserDO::getRoutineOpenid, routineOpenid)
                .last("FOR UPDATE"));
    }

    default int bindRoutineOpenidIfUnbound(Long id, String routineOpenid, String nickname) {
        return update(null, new LambdaUpdateWrapper<MemberUserDO>()
                .set(MemberUserDO::getRoutineOpenid, routineOpenid)
                .set(nickname != null, MemberUserDO::getNickname, nickname)
                .eq(MemberUserDO::getId, id)
                .eq(MemberUserDO::getStatus, CommonStatusEnum.ENABLE.getStatus())
                .isNull(MemberUserDO::getRoutineOpenid));
    }

    default MemberUserDO selectByMobile(String mobile) {
        return selectOne(MemberUserDO::getMobile, mobile);
    }

    default List<MemberUserDO> selectListByNicknameLike(String nickname) {
        return selectList(new LambdaQueryWrapperX<MemberUserDO>()
                .likeIfPresent(MemberUserDO::getNickname, nickname));
    }

    default PageResult<MemberUserDO> selectPage(UserPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<MemberUserDO>()
                .likeIfPresent(MemberUserDO::getLoginType, reqVO.getLoginType())
                .likeIfPresent(MemberUserDO::getUsername, reqVO.getUsername())
                .likeIfPresent(MemberUserDO::getRealName, reqVO.getRealName())
                .likeIfPresent(MemberUserDO::getNickname, reqVO.getNickname())
                .likeIfPresent(MemberUserDO::getMobile, reqVO.getPhone())
                .betweenIfPresent(MemberUserDO::getCreateTime, reqVO.getCreateTime())
                .orderByDesc(MemberUserDO::getId));
    }

    default List<MemberUserDO> selectList(UserExportReqVO reqVO) {
        return selectList(new LambdaQueryWrapperX<MemberUserDO>()
                .likeIfPresent(MemberUserDO::getUsername, reqVO.getUsername())
                .likeIfPresent(MemberUserDO::getRealName, reqVO.getRealName())
                .likeIfPresent(MemberUserDO::getNickname, reqVO.getNickname())
                .eqIfPresent(MemberUserDO::getMobile, reqVO.getPhone())
                .betweenIfPresent(MemberUserDO::getCreateTime, reqVO.getCreateTime())
                .orderByDesc(MemberUserDO::getId));
    }

    // [upstream] Conditional decrement serializes competing orders without allowing overdrafts.
    @Update("update yshop_user set now_money=now_money-#{payPrice}" +
            " where id=#{uid} AND now_money>=#{payPrice} AND #{payPrice}>=0")
    int decPrice(@Param("payPrice") BigDecimal payPrice, @Param("uid") Long uid);

    @Update("update yshop_user set integral=integral-#{score}" +
            " where id=#{uid}")
    int decScore(@Param("score") Integer score, @Param("uid") Long uid);

    @Update("update yshop_user set pay_count=pay_count+1" +
            " where id=#{uid}")
    int incPayCount(@Param("uid") Long uid);

    @Update("update yshop_user set now_money=now_money+#{price}" +
            " where id=#{uid}")
    int incMoney(@Param("uid") Long uid,@Param("price") BigDecimal price);

}
