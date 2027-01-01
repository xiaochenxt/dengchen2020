package io.github.dengchen2020.core.filter;

import io.github.dengchen2020.core.web.mvc.StaticResourceServlet;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.NullMarked;
import org.springframework.web.filter.ShallowEtagHeaderFilter;

/**
 * 扩展 {@link ShallowEtagHeaderFilter}
 * @author xiaochen
 * @since 2025/4/22
 */
@NullMarked
public class DcShallowEtagHeaderFilter extends ShallowEtagHeaderFilter {

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        var servletName = request.getHttpServletMapping().getServletName();
        return StaticResourceServlet.SERVLET_NAME.equals(servletName); // 静态资源使用Last-Modified就行了，不需要浪费CPU额外使用Etag
    }

}
