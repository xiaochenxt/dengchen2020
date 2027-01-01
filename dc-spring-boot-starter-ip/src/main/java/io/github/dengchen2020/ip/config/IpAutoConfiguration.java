package io.github.dengchen2020.ip.config;

import com.maxmind.db.Reader;
import io.github.dengchen2020.ip.service.impl.mmdb.IpMmdbServiceImpl;
import io.github.dengchen2020.ip.service.impl.xdb.IpXdbServiceImpl;
import io.github.dengchen2020.ip.service.impl.xdb.IpXdbV2ServiceImpl;
import org.lionsoul.ip2region.service.InvalidConfigException;
import org.lionsoul.ip2region.xdb.Searcher;
import org.lionsoul.ip2region.xdb.XdbException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.io.IOException;

/**
 * ip查询配置
 * @author xiaochen
 * @since 2023/5/6
 */
@Configuration(proxyBeanMethods = false)
public final class IpAutoConfiguration {

    @ConditionalOnProperty("dc.ip.v4.location")
    @ConditionalOnClass(Searcher.class)
    @Configuration(proxyBeanMethods = false)
    static class XdbConfiguration {

        @ConditionalOnBooleanProperty(name = "dc.ip.use-v2", havingValue = false, matchIfMissing = true)
        @ConditionalOnMissingBean
        @Bean
        static IpXdbServiceImpl ipXdbService(Environment environment) {
            var ipv4Location = environment.getRequiredProperty("dc.ip.v4.location");
            var ipv6Location = environment.getProperty("dc.ip.v6.location","ipv6.xdb");
            var verify = environment.getProperty("dc.ip.verify", boolean.class, false);
            return new IpXdbServiceImpl(ipv4Location, ipv6Location, verify);
        }

        @ConditionalOnBooleanProperty(name = "dc.ip.use-v2")
        @ConditionalOnMissingBean
        @Bean
        static IpXdbV2ServiceImpl ipXdbV2Service(Environment environment) throws IOException, InvalidConfigException, XdbException, InterruptedException {
            var ipv4Location = environment.getRequiredProperty("dc.ip.v4.location");
            var ipv6Location = environment.getProperty("dc.ip.v6.location","ipv6.xdb");
            boolean verify = environment.getProperty("dc.ip.verify", boolean.class, false);
            var bufferCache = environment.getProperty("dc.ip.buffer-cache.enabled", boolean.class, true);
            var ipv4SearchCount = environment.getProperty("dc.ip.v4.searcher-count", int.class, 20);
            var ipv6SearchCount = environment.getProperty("dc.ip.v6.searcher-count", int.class, 20);
            if (bufferCache) return new IpXdbV2ServiceImpl(ipv4Location, ipv6Location, verify);
            return new IpXdbV2ServiceImpl(ipv4Location, ipv6Location, ipv4SearchCount, ipv6SearchCount, verify);
        }

    }

    @ConditionalOnProperty("dc.ip.mmdb.city-location")
    @ConditionalOnClass(Reader.class)
    @Configuration(proxyBeanMethods = false)
    static class MmdbConfiguration {

        @ConditionalOnMissingBean
        @Bean
        static IpMmdbServiceImpl ipMmdbService(Environment environment) {
            var cityLocation = environment.getRequiredProperty("dc.ip.mmdb.city-location");
            var asnLocation = environment.getProperty("dc.ip.mmdb.asn-location", "GeoLite2-ASN.mmdb");
            var locale = environment.getProperty("dc.ip.mmdb.locale", "zh-CN");
            return new IpMmdbServiceImpl(cityLocation, asnLocation, locale);
        }

    }

}
