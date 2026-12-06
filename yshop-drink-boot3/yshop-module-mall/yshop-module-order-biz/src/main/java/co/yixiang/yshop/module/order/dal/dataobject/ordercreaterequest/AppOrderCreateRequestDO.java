package co.yixiang.yshop.module.order.dal.dataobject.ordercreaterequest;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * Permanent mapping from an authenticated create request to its canonical order.
 */
@Data
@TableName("yshop_order_create_request")
public class AppOrderCreateRequestDO implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;

    private Long uid;

    private String requestId;

    private String intentHash;

    private String orderId;
}
