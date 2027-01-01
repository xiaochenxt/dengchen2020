IP 地址归属地查询，支持 ip2region xdb 与 MaxMind GeoLite2 mmdb 数据包，支持 IPv4 和 IPv6。mmdb 实现通过内存映射读取，不依赖 Jackson。

```xml
<dependency>
    <groupId>io.github.dengchen2020</groupId>
    <artifactId>dc-spring-boot-starter-ip</artifactId>
</dependency>
```

`ip2region` 和 `maxmind-db` 均为 optional 依赖，按需显式引入（需与 classpath 中的库及数据包位置同时满足才会注册对应 bean）：

```xml
<!-- 使用 xdb 数据包时引入 -->
<dependency>
    <groupId>org.lionsoul</groupId>
    <artifactId>ip2region</artifactId>
</dependency>
<!-- 使用 GeoLite2 mmdb 数据包时引入 -->
<dependency>
    <groupId>com.maxmind.db</groupId>
    <artifactId>maxmind-db</artifactId>
</dependency>
```

使用方式：

```java
@Resource
private IpService ipService;

// 查询 IP 归属地
IpInfo info = ipService.getInfo("114.114.114.114");
info.ip();          // 114.114.114.114
info.country();     // 中国
info.province();    // 江苏
info.city();        // 南京
info.district();    // 秦淮区
info.isp();         // 电信

// 完整 IpInfo 包含以下字段：
// ip, continent(大洲), country, province, city, district, isp,
// longitude, latitude, areaCode, cityCode, zipCode, timeZone,
// currency, elevation, weatherStation, alpha2Code
```

properties 配置：

```properties
# xdb 数据包文件路径（配置 dc.ip.v4.location 时注册 xdb bean）
dc.ip.v4.location=C:/ip/ip.xdb
dc.ip.v6.location=ipv6.xdb

# 是否验证数据包有效性（仅首次需要，验证通过后可改为 false）
dc.ip.verify=false

# 使用 V2 版本（需要 2025 年 10 月后生成的新 xdb 数据包）
dc.ip.use-v2=false

# V2 全内存缓存模式（默认启用）
dc.ip.buffer-cache.enabled=true
# V2 非全缓存模式下的 searcher 数量
dc.ip.v4.searcher-count=20
dc.ip.v6.searcher-count=20

# 配置城市数据包路径即注册 mmdb bean（单个文件同时支持 IPv4 和 IPv6；可与 xdb 同时注册，两种位置都不配则不注册 IpService）
# 同时注册多个 IpService 时按 bean 名注入，如 @Resource(name = "ipMmdbService") 或 @Qualifier("ipMmdbService")
dc.ip.mmdb.city-location=C:/geoip/GeoLite2-City.mmdb
# ASN 数据包路径（可选，用于填充 isp 运营商字段，文件不存在则不填充）
dc.ip.mmdb.asn-location=C:/geoip/GeoLite2-ASN.mmdb
# 名称语言代码（默认 zh-CN）
dc.ip.mmdb.locale=zh-CN
```

mmdb 字段映射：`continent/country/city` 取 `names` 中对应 `locale` 的名称，`province` 取最末级 `subdivisions`，`alpha2Code` 取 `country.iso_code`，`zipCode` 取 `postal.code`，`longitude/latitude/timeZone` 取 `location`，`isp` 取 ASN 的 `autonomous_system_organization`。未命中（如内网 IP）返回仅含 `ip` 的 `IpInfo`。
