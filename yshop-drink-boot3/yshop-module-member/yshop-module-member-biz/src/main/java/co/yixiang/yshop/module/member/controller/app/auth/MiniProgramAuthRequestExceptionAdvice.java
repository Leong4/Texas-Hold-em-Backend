package co.yixiang.yshop.module.member.controller.app.auth;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.core.Ordered;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.core.annotation.Order;

import static co.yixiang.yshop.module.member.enums.ErrorCodeConstants.MINI_AUTH_LOGIN_BAD;

/** Avoids the global raw-body error logger for malformed member authentication payloads. */
@RestControllerAdvice(assignableTypes = {AppMiniProgramAuthController.class, AppAuthController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class MiniProgramAuthRequestExceptionAdvice {

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class})
    public CommonResult<?> malformedRequest(Exception ignored) {
        return CommonResult.error(MINI_AUTH_LOGIN_BAD.getCode(), MINI_AUTH_LOGIN_BAD.getMsg());
    }
}
