package io.github.dengchen2020.core.security.context;

import io.github.dengchen2020.core.security.principal.Authentication;
import io.github.dengchen2020.core.utils.Errors;
import io.github.dengchen2020.core.utils.RunnableOp;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 认证信息上下文管理
 * @author xiaochen
 * @since 2024/4/25
 */
public class AuthenticationContext {

    private static final ScopedValue<Authentication> AUTHENTICATION = ScopedValue.newInstance();

    public static void runWith(Authentication authentication, RunnableOp task) {
        if (authentication == null) {
            Errors.sneakyRun(task);
        } else {
            ScopedValue.where(AUTHENTICATION, authentication).run(() -> Errors.sneakyRun(task));
        }
    }

    public static void runWith(Authentication authentication, Runnable task) {
        if (authentication == null) {
            task.run();
        } else {
            ScopedValue.where(AUTHENTICATION, authentication).run(task);
        }
    }

    public static <T, X extends Throwable> T callWith(Authentication authentication, ScopedValue.CallableOp<? extends T, X> task) throws X {
        return authentication == null ? task.call() : ScopedValue.where(AUTHENTICATION, authentication).call(task);
    }

    /**
     * 获取认证信息
     * @return 认证信息
     */
    public static Authentication get() {
        if (AUTHENTICATION.isBound()) return AUTHENTICATION.get();
        var requestAttributes = RequestContextHolder.getRequestAttributes();
        if (requestAttributes instanceof ServletRequestAttributes servletRequestAttributes) {
            var userPrincipal = servletRequestAttributes.getRequest().getUserPrincipal();
            if (userPrincipal != null) {
                if (userPrincipal instanceof Authentication authentication) {
                    return authentication;
                }
                throw new IllegalStateException("userPrincipal is not an instance of Authentication, userPrincipal: " + userPrincipal);
            }
        }
        return null;
    }

}
