package io.github.dengchen2020.security.authentication.web;

import io.github.dengchen2020.core.security.principal.Authentication;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.springframework.web.util.WebUtils;

/**
 * 包装HttpServletRequest对象
 *
 * @author xiaochen
 */
public final class AuthenticationHttpServletRequestWrapper extends HttpServletRequestWrapper {

    private Authentication authentication;

    /**
     * 包装给定的HttpServletRequest对象
     */
    public AuthenticationHttpServletRequestWrapper(final HttpServletRequest request) {
        super(request);
    }

    /**
     * 从请求包装链中获取当前包装对象
     *
     * @param request 请求对象
     * @return 包装对象，请求未经过身份认证过滤器时为null
     */
    public static AuthenticationHttpServletRequestWrapper unwrap(HttpServletRequest request) {
        return WebUtils.getNativeRequest(request, AuthenticationHttpServletRequestWrapper.class);
    }

    public void setAuthentication(Authentication authentication) {
        this.authentication = authentication;
    }

    public Authentication getAuthentication() {
        return authentication;
    }

    @Override
    public String getRemoteUser() {
        if (authentication == null) return null;
        var userId = authentication.userId();
        return userId != null ? userId : authentication.toString();
    }

    @Override
    public java.security.Principal getUserPrincipal() {
        return authentication;
    }

}
