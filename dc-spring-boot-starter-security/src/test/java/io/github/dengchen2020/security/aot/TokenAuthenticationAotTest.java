package io.github.dengchen2020.security.aot;

import io.github.dengchen2020.core.aot.BindingCallScanner;
import io.github.dengchen2020.core.aot.BindingResolver;
import io.github.dengchen2020.core.security.principal.Authentication;
import io.github.dengchen2020.security.authentication.token.RedisSimpleTokenService;
import io.github.dengchen2020.security.authentication.token.RedisTokenService;
import io.github.dengchen2020.security.authentication.token.TokenService;
import org.junit.jupiter.api.Test;
import org.springframework.asm.ClassReader;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.SpringBootConfiguration;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 调用点样例仅供字节码扫描，不直接执行。 */
@SuppressWarnings("unused")
public class TokenAuthenticationAotTest {

    @Test
    void createTokenAndRefreshResolveAuthenticationTypes() throws Exception {
        var calls = scan(ValidCalls.class);
        assertEquals(8, calls.size());
        assertEquals(Set.of(UserAuth.class), resolve(calls));
    }

    @Test
    void ternaryArgumentResolvesAuthenticationTypes() throws Exception {
        var calls = scan(TernaryCalls.class);
        assertEquals(1, calls.size());
        assertEquals(Set.of(UserAuth.class), resolve(calls));
    }

    @Test
    void interfaceArgumentFailsFast() throws Exception {
        var calls = scan(InterfaceCalls.class);
        assertEquals(1, calls.size());
        var error = assertThrows(IllegalStateException.class, () -> resolve(calls));
        assertTrue(error.getMessage().contains("Authentication"), error.getMessage());
    }

    @Test
    void skipsWhenTokenServiceIsAbsent() {
        var loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("io.github.dengchen2020.security.authentication.token.")) {
                    throw new ClassNotFoundException(name);
                }
                return super.loadClass(name, resolve);
            }
        };
        var factory = new DefaultListableBeanFactory();
        factory.setBeanClassLoader(loader);
        factory.registerSingleton("application", new Application());
        assertNull(new TokenAuthenticationAotProcessor().processAheadOfTime(factory));
    }

    private static Set<Class<?>> resolve(List<BindingCallScanner.CallSite> calls) {
        return BindingResolver.resolve(calls, TokenAuthenticationAotTest.class.getClassLoader(),
                TokenAuthenticationAotProcessor.LABEL);
    }

    private static List<BindingCallScanner.CallSite> scan(Class<?> type) throws IOException {
        try (var in = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            var calls = new ArrayList<BindingCallScanner.CallSite>();
            BindingCallScanner.scanClass(new ClassReader(Objects.requireNonNull(in)), calls,
                    TokenAuthenticationAotProcessor.OWNER_RULES);
            return calls;
        }
    }

    public static class UserAuth implements Authentication {
        @Override
        public String userId() {
            return "1";
        }
    }

    @SpringBootConfiguration
    public static class Application {}

    public static class ValidCalls {
        public void call(TokenService tokenService, RedisTokenService redisTokenService,
                         RedisSimpleTokenService simpleTokenService) {
            tokenService.createToken(new UserAuth());
            redisTokenService.createToken(new UserAuth());
            redisTokenService.createToken(new UserAuth(), 5);
            redisTokenService.createToken(new UserAuth(), 5, 60);
            redisTokenService.refreshAuthentication(new UserAuth());
            simpleTokenService.createToken(new UserAuth());
            simpleTokenService.createToken(new UserAuth(), 60);
            simpleTokenService.refreshAuthentication(new UserAuth());
        }
    }

    public static class TernaryCalls {
        public void call(RedisTokenService redisTokenService, UserAuth auth, boolean flag) {
            redisTokenService.createToken(auth, flag ? 20 : 5);
        }
    }

    public static class InterfaceCalls {
        public void call(TokenService tokenService, Authentication authentication) {
            tokenService.createToken(authentication);
        }
    }
}
