package io.github.dengchen2020.security.permission;

import io.github.dengchen2020.core.interceptor.BaseHandlerMethodInterceptor;
import io.github.dengchen2020.security.annotation.HasPermission;
import io.github.dengchen2020.security.authentication.web.AuthenticationHttpServletRequestWrapper;
import io.github.dengchen2020.security.exception.NoPermissionException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NullMarked;
import org.springframework.web.method.HandlerMethod;

/**
 * 权限校验拦截器
 *
 * @author xiaochen
 * @since 2024/7/22
 */
@NullMarked
public class PermissionVerifyInterceptor extends BaseHandlerMethodInterceptor {

    private final PermissionVerifier permissionVerifier;

    public PermissionVerifyInterceptor(PermissionVerifier permissionVerifier) {
        this.permissionVerifier = permissionVerifier;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, HandlerMethod handlerMethod) {
        var authentication = AuthenticationHttpServletRequestWrapper.unwrap(request).getAuthentication();
        if (authentication != null) {
            if (authentication.anonymous()) return true;
        }
        var hasPermission = handlerMethod.getMethod().getAnnotation(HasPermission.class);
        if (hasPermission == null) hasPermission = handlerMethod.getBeanType().getAnnotation(HasPermission.class);
        if (hasPermission == null) return true;
        var permissions = hasPermission.value().length == 0 ? new String[]{request.getRequestURI()} : hasPermission.value();
        if (authentication == null) throw new NoPermissionException("您没有经过身份认证", permissions);
        if (permissionVerifier.hasPermission(authentication, permissions)) return true;
        throw new NoPermissionException(permissions);
    }

}
