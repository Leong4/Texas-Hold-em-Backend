package co.yixiang.yshop.module.member.dal.mysql.legacyclaim;

import co.yixiang.yshop.framework.mybatis.core.mapper.BaseMapperX;
import co.yixiang.yshop.module.member.dal.dataobject.legacyclaim.MemberLegacyClaimDO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface MemberLegacyClaimMapper extends BaseMapperX<MemberLegacyClaimDO> {

    default MemberLegacyClaimDO selectByMemberUserIdForUpdate(Long memberUserId) {
        return selectOne(new LambdaQueryWrapper<MemberLegacyClaimDO>()
                .eq(MemberLegacyClaimDO::getMemberUserId, memberUserId)
                .last("FOR UPDATE"));
    }

    default MemberLegacyClaimDO selectByLegacyIdentityForUpdate(String legacySource, String legacyMemberId) {
        return selectOne(new LambdaQueryWrapper<MemberLegacyClaimDO>()
                .eq(MemberLegacyClaimDO::getLegacySource, legacySource)
                .eq(MemberLegacyClaimDO::getLegacyMemberId, legacyMemberId)
                .last("FOR UPDATE"));
    }
}
