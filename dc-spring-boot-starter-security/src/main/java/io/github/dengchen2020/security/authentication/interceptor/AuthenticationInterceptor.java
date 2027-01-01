package io.github.dengchen2020.security.authentication.interceptor;

import io.github.dengchen2020.core.interceptor.BaseHandlerMethodInterceptor;
import io.github.dengchen2020.core.security.principal.Authentication;
import io.github.dengchen2020.security.annotation.NoTokenRequired;
import io.github.dengchen2020.security.authentication.web.AuthenticationHttpServletRequestWrapper;
import io.github.dengchen2020.security.exception.SessionTimeOutException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NullMarked;
import org.springframework.web.method.HandlerMethod;

/**
 * 身份认证拦截器
 * @author xiaochen
 * @since 2024/4/24
 */
@NullMarked
public class AuthenticationInterceptor extends BaseHandlerMethodInterceptor {

    public static final String EXCEPTION_MESSAGE = AuthenticationInterceptor.class.getName() + ".exceptionMessage";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, HandlerMethod handlerMethod) {
        var userPrincipal = request.getUserPrincipal();
        if (userPrincipal != null) {
            if (userPrincipal instanceof Authentication authentication) {
                authentication.afterAuthentication(request);
            }
            return true;
        }
        var noTokenRequired = handlerMethod.getMethod().getAnnotation(NoTokenRequired.class);
        if (noTokenRequired == null) noTokenRequired = handlerMethod.getBeanType().getAnnotation(NoTokenRequired.class);
        if (noTokenRequired != null) {
            AuthenticationHttpServletRequestWrapper.unwrap(request).setAuthentication(Authentication.createAnonymous(null));
            return true;
        }
        var exceptionMessage = request.getAttribute(EXCEPTION_MESSAGE);
        if (exceptionMessage != null) throw new SessionTimeOutException(exceptionMessage.toString());
        throw new SessionTimeOutException();
    }

}
