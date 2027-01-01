package io.github.dengchen2020.ip.service.impl.mmdb;

import com.maxmind.db.Reader;
import io.github.dengchen2020.ip.model.IpInfo;
import io.github.dengchen2020.ip.service.IpService;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.util.StringUtils;
import org.springframework.util.unit.DataSize;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.util.List;
import java.util.Map;

/**
 * MaxMind mmdb读取实现（GeoLite2-City 与可选 GeoLite2-ASN），通过内存映射文件读取，单个数据包同时支持 IPv4 和 IPv6
 * <p>详见：<a href="https://dev.maxmind.com/geoip/geolite2-free-geolocation-data">GeoLite2</a></p>
 * @author xiaochen
 * @since 2026/12/30
 */
@NullMarked
public class IpMmdbServiceImpl implements IpService, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(IpMmdbServiceImpl.class);

    private final Reader cityReader;
    @Nullable private final Reader asnReader;
    private final String locale;

    public IpMmdbServiceImpl(String cityDataPath, @Nullable String asnDataPath, String locale) {
        var cityFile = new File(cityDataPath);
        if (!cityFile.isFile()) {
            throw new IllegalArgumentException("未找到mmdb城市数据包，请将其放置在" + cityFile.getAbsolutePath());
        }
        cityReader = open(cityFile);
        log.info("mmdb城市数据包加载完成，占用{}MB", DataSize.ofBytes(cityFile.length()).toMegabytes());
        this.locale = locale;

        if (asnDataPath != null) {
            var asnFile = new File(asnDataPath);
            if (asnFile.isFile()) {
                asnReader = open(asnFile);
                log.info("mmdbASN数据包加载完成，占用{}MB", DataSize.ofBytes(asnFile.length()).toMegabytes());
                return;
            }
            if (log.isDebugEnabled()) log.debug("未找到mmdbASN数据包，查询结果将不包含isp信息，数据包路径：{}", asnFile.getAbsolutePath());
        }
        asnReader = null;
    }

    @Override
    public IpInfo getInfo(String ip) {
        if (!StringUtils.hasText(ip)) return new IpInfo(ip);
        try {
            var address = InetAddress.ofLiteral(ip);
            var city = cityReader.get(address, Map.class);
            if (city == null) return new IpInfo(ip);
            var asn = asnReader == null ? null : asnReader.get(address, Map.class);
            return convert(ip, city, asn);
        } catch (Exception e) {
            log.error("获取ip信息失败：{}", e.toString());
            return new IpInfo(ip);
        }
    }

    protected IpInfo convert(String ip, Map<?, ?> city, @Nullable Map<?, ?> asn) {
        var countryMap = child(city, "country");
        var location = child(city, "location");
        var postal = child(city, "postal");
        return new IpInfo(ip,
                name(child(city, "continent")),
                name(countryMap),
                provinceName(city),
                name(child(city, "city")),
                null,
                asn == null ? null : text(asn.get("autonomous_system_organization")),
                location == null ? null : text(location.get("longitude")),
                location == null ? null : text(location.get("latitude")),
                null,
                null,
                postal == null ? null : text(postal.get("code")),
                location == null ? null : text(location.get("time_zone")),
                null,
                null,
                null,
                countryMap == null ? null : text(countryMap.get("iso_code")));
    }

    @Override
    public void destroy() {
        try {
            cityReader.close();
        } catch (IOException e) {
            log.error("关闭mmdb城市查询对象失败：", e);
        }
        if (asnReader != null) {
            try {
                asnReader.close();
            } catch (IOException e) {
                log.error("关闭mmdbASN查询对象失败：", e);
            }
        }
    }

    private static Reader open(File file) {
        try {
            return new Reader(file);
        } catch (IOException e) {
            throw new IllegalArgumentException("mmdb数据包加载失败：" + file.getAbsolutePath(), e);
        }
    }

    private @Nullable String name(@Nullable Map<?, ?> node) {
        if (node == null) return null;
        var names = child(node, "names");
        if (names == null) return null;
        return text(names.get(locale));
    }

    private @Nullable String provinceName(Map<?, ?> city) {
        var subdivisions = city.get("subdivisions");
        if (!(subdivisions instanceof List<?> list) || list.isEmpty()) return null;
        var last = list.getLast();
        return last instanceof Map<?, ?> sub ? name(sub) : null;
    }

    private static @Nullable Map<?, ?> child(Map<?, ?> map, String key) {
        var value = map.get(key);
        return value instanceof Map<?, ?> child ? child : null;
    }

    private static @Nullable String text(@Nullable Object value) {
        return value == null ? null : value.toString();
    }

}
