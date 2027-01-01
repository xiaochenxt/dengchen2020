package io.github.dengchen2020.security.authentication.token;

import io.github.dengchen2020.core.security.principal.Authentication;
import io.github.dengchen2020.core.security.principal.SimpleUserAuthentication;
import io.github.dengchen2020.security.exception.SessionTimeOutException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

class JwtTokenServiceTest {

    private JwtTokenService createService() {
        var service = new JwtTokenService("123456", 3600, 0, "dc-token");
        var beanFactory = new DefaultListableBeanFactory();
        beanFactory.registerSingleton("authenticationConvert", (AuthenticationConvert) () -> SimpleUserAuthentication.class);
        service.setBeanFactory(beanFactory);
        service.afterPropertiesSet();
        return service;
    }

    @Test
    void createAndReadToken() {
        var service = createService();
        var auth = new SimpleUserAuthentication("1");
        auth.setAttribute("name", "xiaochen");
        var tokenInfo = service.createToken(auth);
        assertNull(tokenInfo.refreshToken());
        var read = Objects.requireNonNull(service.readToken(tokenInfo.token()));
        assertInstanceOf(SimpleUserAuthentication.class, read);
        assertEquals("1", read.userId());
        assertEquals("xiaochen", read.getAttribute("name"));
    }

    @Test
    void refreshTokenRoundTrip() {
        var service = new JwtTokenService("123456", 3600, 86400, "dc-token") {
            @Override
            protected Authentication checkRefreshToken(String jti, String sub) {
                return Authentication.create(sub);
            }
        };
        var beanFactory = new DefaultListableBeanFactory();
        beanFactory.registerSingleton("authenticationConvert", (AuthenticationConvert) () -> SimpleUserAuthentication.class);
        service.setBeanFactory(beanFactory);
        service.afterPropertiesSet();

        var tokenInfo = service.createToken(Authentication.create("1"));
        var refreshed = service.refreshToken(Objects.requireNonNull(tokenInfo.refreshToken()));
        var read = Objects.requireNonNull(service.readToken(refreshed.token()));
        assertEquals("1", read.userId());
        assertThrows(SessionTimeOutException.class, () -> service.refreshToken("invalid"));
    }

}
