package co.yixiang.yshop.module.system.service.logger;

import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.common.util.object.BeanUtils;
import co.yixiang.yshop.module.system.api.logger.dto.LoginLogCreateReqDTO;
import co.yixiang.yshop.module.system.controller.admin.logger.vo.loginlog.LoginLogPageReqVO;
import co.yixiang.yshop.module.system.dal.dataobject.logger.LoginLogDO;
import co.yixiang.yshop.module.system.dal.mysql.logger.LoginLogMapper;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;

import static co.yixiang.yshop.module.system.enums.logger.LoginResultEnum.SUCCESS;

import jakarta.annotation.Resource;

/**
 * 登录日志 Service 实现
 */
@Service
@Validated
public class LoginLogServiceImpl implements LoginLogService {

    @Resource
    private LoginLogMapper loginLogMapper;

    @Resource
    private PlatformTransactionManager transactionManager;

    @Override
    public PageResult<LoginLogDO> getLoginLogPage(LoginLogPageReqVO pageReqVO) {
        return loginLogMapper.selectPage(pageReqVO);
    }

    @Override
    public void createLoginLog(LoginLogCreateReqDTO reqDTO) {
        LoginLogDO loginLog = BeanUtils.toBean(reqDTO, LoginLogDO.class);
        if (Objects.equals(SUCCESS.getResult(), reqDTO.getResult())) {
            // A successful login must not outlive a failed caller transaction.
            loginLogMapper.insert(loginLog);
            return;
        }
        // Denied attempts remain auditable even when authentication rolls back.
        TransactionTemplate auditTransaction = new TransactionTemplate(transactionManager);
        auditTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        auditTransaction.executeWithoutResult(status -> loginLogMapper.insert(loginLog));
    }

}
