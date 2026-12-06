package co.yixiang.yshop.module.member.dal.dataobject.legacyclaim;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** Internal audit of a verified legacy-member claim; contains no phone or token data. */
@TableName("yshop_member_legacy_claim")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MemberLegacyClaimDO {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** Tenant owning this claim, matching the member's tenant. */
    private Long tenantId;

    private Long memberUserId;

    private String legacySource;

    private String legacyMemberId;

    private String legacyImportBatch;

    private String claimChannel;

    private LocalDateTime claimedAt;
}
