package io.github.dengchen2020.aot;

import io.github.dengchen2020.aot.utils.AotUtils;
import org.springframework.aot.hint.*;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import static io.github.dengchen2020.aot.utils.CollectUtils.EMPTY_STRING_ARRAY;

/**
 * 基本注册
 * @author xiaochen
 * @since 2025/5/23
 */
class DcRuntimeHintsRegistrar implements RuntimeHintsRegistrar {

    @Override
    public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
        AotUtils aotUtils = new AotUtils(hints, classLoader);
        caffeine(aotUtils);
        phonenumbers(aotUtils);
        alipay(aotUtils);
        aliyuncs(aotUtils);
        springai(aotUtils);
        telegram(aotUtils);
        geom(aotUtils);
        //jackson(aotUtils);
        mybatis(aotUtils);
        jedis(aotUtils);
        maxmind(aotUtils);
    }

    /**
     * caffine的基本反射注册，正常情况下足够了
     */
    private void caffeine(AotUtils aotUtils) {
        Class<?> nodeFactory = aotUtils.loadClass("com.github.benmanes.caffeine.cache.NodeFactory");
        if (nodeFactory != null) {
            aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().reflection().registerTypes(TypeReference.listOf(aotUtils.toClassArray(
                    "com.github.benmanes.caffeine.cache.PD","com.github.benmanes.caffeine.cache.PDA","com.github.benmanes.caffeine.cache.PDAMS",
                    "com.github.benmanes.caffeine.cache.PDW", "com.github.benmanes.caffeine.cache.PDWMS","com.github.benmanes.caffeine.cache.PS",
                    "com.github.benmanes.caffeine.cache.PSA","com.github.benmanes.caffeine.cache.PSAMS","com.github.benmanes.caffeine.cache.PSW",
                    "com.github.benmanes.caffeine.cache.PSWMS")), builder -> builder.onReachableType(nodeFactory)
                    .withField("FACTORY")
                    .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE)));
        }
        Class<?> localCacheFactory = aotUtils.loadClass("com.github.benmanes.caffeine.cache.LocalCacheFactory");
        if (localCacheFactory != null) {
            aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().reflection().registerTypes(TypeReference.listOf(aotUtils.toClassArray(
                    "com.github.benmanes.caffeine.cache.SIMSA","com.github.benmanes.caffeine.cache.SIMSW",
                    "com.github.benmanes.caffeine.cache.SSMSA","com.github.benmanes.caffeine.cache.SSMSW")), builder -> builder.onReachableType(localCacheFactory)
                    .withField("FACTORY")
                    .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE)));
        }
    }

    private void phonenumbers(AotUtils aotUtils) {
        Class<?> phoneNumberUtil =  aotUtils.loadClass("com.google.i18n.phonenumbers.PhoneNumberUtil");
        if (phoneNumberUtil == null) return;
        // 这里仅添加中国大陆、中国香港、中国澳门、中国台湾、俄罗斯、新加坡、美国、韩国的手机号元数据，需要其他的自行添加
        aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.registerPattern(TypeReference.of(phoneNumberUtil),"com/google/i18n/phonenumbers/data/PhoneNumberMetadataProto_CN",
                "com/google/i18n/phonenumbers/data/PhoneNumberMetadataProto_HK",
                "com/google/i18n/phonenumbers/data/PhoneNumberMetadataProto_MO",
                "com/google/i18n/phonenumbers/data/PhoneNumberMetadataProto_TW",
                "com/google/i18n/phonenumbers/data/PhoneNumberMetadataProto_RU",
                "com/google/i18n/phonenumbers/data/PhoneNumberMetadataProto_SG",
                "com/google/i18n/phonenumbers/data/PhoneNumberMetadataProto_US",
                "com/google/i18n/phonenumbers/data/PhoneNumberMetadataProto_KR"));
    }

    private void alipay(AotUtils aotUtils) {
        Class<?> alipayResponse = aotUtils.loadClass("com.alipay.api.AlipayResponse");
        if (alipayResponse == null) return;
        aotUtils.collectClass(alipayResponse::isAssignableFrom,"com.alipay.api").forEach(response -> {
            aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().reflection().registerType(response,
                    builder -> builder.onReachableType(response)
                            .withMembers(MemberCategory.INVOKE_DECLARED_METHODS, MemberCategory.ACCESS_DECLARED_FIELDS)
                            .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE)));
            var cs = response.getDeclaredClasses();
            for (var c : cs) {
                aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().reflection().registerType(c,
                        builder -> builder.onReachableType(c)
                                .withMembers(MemberCategory.INVOKE_DECLARED_METHODS, MemberCategory.ACCESS_DECLARED_FIELDS)
                                .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE)));
            }
        });
    }

    private void aliyuncs(AotUtils aotUtils) {
        if (!aotUtils.isPresent("com.aliyuncs.http.HttpClientFactory")) return;
        Class<?> apacheHttpClient = aotUtils.loadClass("com.aliyuncs.http.clients.ApacheHttpClient");
        if (apacheHttpClient == null) return;
        aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().reflection().registerType(apacheHttpClient));
        aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.registerPattern(TypeReference.of(apacheHttpClient),"endpoints.json"));
        var acsResponse = aotUtils.loadClass("com.aliyuncs.AcsResponse");
        aotUtils.collectClass(acsResponse::isAssignableFrom,"com.aliyuncs").forEach(response -> {
            aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().reflection().registerType(response,
                    builder -> builder.onReachableType(response)
                            .withMembers(MemberCategory.INVOKE_DECLARED_METHODS, MemberCategory.ACCESS_DECLARED_FIELDS)
                            .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE)));
            var cs = response.getDeclaredClasses();
            for (var c : cs) {
                aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().reflection().registerType(c,
                        builder -> builder.onReachableType(c)
                                .withMembers(MemberCategory.INVOKE_DECLARED_METHODS, MemberCategory.ACCESS_DECLARED_FIELDS)
                                .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE)));
            }
        });
    }

    private void springai(AotUtils aotUtils) {
        var embeddingOptions = aotUtils.loadClass("com.openai.models.embeddings.Embedding");
        if (embeddingOptions != null) {
            aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.registerReflection(embeddingOptions));
        }
    }

    private void telegram(AotUtils aotUtils) {
        var apiResponse = aotUtils.loadClass("org.telegram.telegrambots.meta.api.objects.ApiResponse");
        if (apiResponse == null) return;
        var botApiObject = aotUtils.loadClass("org.telegram.telegrambots.meta.api.interfaces.BotApiObject");
        aotUtils.collectClass(botApiObject::isAssignableFrom,"org.telegram.telegrambots.meta.api").forEach(apiObject -> {
            aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().reflection().registerType(apiObject,
                    builder -> builder.onReachableType(apiObject)
                            .withMembers(MemberCategory.INVOKE_DECLARED_METHODS, MemberCategory.ACCESS_DECLARED_FIELDS)
                            .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE)));
            var cs = apiObject.getDeclaredClasses();
            for (var c : cs) {
                aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().reflection().registerType(c,
                        builder -> builder.onReachableType(c)
                                .withMembers(MemberCategory.INVOKE_DECLARED_METHODS, MemberCategory.ACCESS_DECLARED_FIELDS)
                                .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE)));
            }
        });
    }

    private void geom(AotUtils aotUtils) {
        var geometry = aotUtils.loadClass("org.geolatte.geom.Geometry");
        if (geometry == null) return;
        var classes = aotUtils.collectClass("org.geolatte.geom.codec");
        var wkbDecoder = aotUtils.loadClass("org.geolatte.geom.codec.WkbDecoder");
        if (wkbDecoder != null) {
            classes.stream().filter(wkbDecoder::isAssignableFrom).forEach(c -> aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().reflection()
                    .registerType(c, builder -> builder.onReachableType(c)
                            .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE))));
            aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.registerPattern(TypeReference.of(wkbDecoder), "spatial_ref_sys.txt"));
        }
        var wktDecoder = aotUtils.loadClass("org.geolatte.geom.codec.WktEncoder");
        if (wktDecoder != null) {
            classes.stream().filter(wktDecoder::isAssignableFrom).forEach(c -> aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().reflection()
                    .registerType(c, builder -> builder.onReachableType(c)
                            .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE))));
        }
        var wkbEncoder = aotUtils.loadClass("org.geolatte.geom.codec.WkbEncoder");
        if (wkbEncoder != null) {
            classes.stream().filter(wkbEncoder::isAssignableFrom).forEach(c -> aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().reflection()
                    .registerType(c, builder -> builder.onReachableType(c)
                            .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE))));
        }
        var wktEncoder = aotUtils.loadClass("org.geolatte.geom.codec.WktEncoder");
        if (wktEncoder != null) {
            classes.stream().filter(wktEncoder::isAssignableFrom).forEach(c -> aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().reflection()
                    .registerType(c, builder -> builder.onReachableType(c)
                            .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE))));
        }
    }

    private void jackson(AotUtils aotUtils) {
        var objectMapper = aotUtils.loadClass("com.fasterxml.jackson.databind.ObjectMapper");
        if (objectMapper != null) {
            aotUtils.collectClass("com.fasterxml.jackson.databind.node").forEach(c -> {
                aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.registerSerializable(TypeReference.of(c), c));
            });
        }
        var toolsObjectMapper = aotUtils.loadClass("tools.jackson.databind.ObjectMapper");
        if (toolsObjectMapper != null) {
            aotUtils.collectClass("tools.jackson.databind.node").forEach(c -> {
                aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.registerSerializable(TypeReference.of(c), c));
            });
        }
    }

    private void mybatis(AotUtils aotUtils) {
        var wrapper = aotUtils.loadClass("com.baomidou.mybatisplus.core.conditions.Wrapper");
        if (wrapper != null) return; // 由于mybatis-plus在3.5.17及以上版本已经支持了native-image，所以使用mybatis-plus的不需要再注册了
        var sqlSessionFactory = aotUtils.loadClass("org.apache.ibatis.session.SqlSessionFactory");
        if (sqlSessionFactory == null) return;
        var hints = aotUtils.hints();
        hints.reflection().registerTypes(List.of(TypeReference.of("org.apache.ibatis.scripting.defaults.RawLanguageDriver")
                ,TypeReference.of("org.apache.ibatis.scripting.xmltags.XMLLanguageDriver")),
                builder -> builder.onReachableType(TypeReference.of("org.apache.ibatis.scripting.LanguageDriverRegistry"))
                        .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE));
        hints.reflection().registerTypes(List.of(TypeReference.of("org.apache.ibatis.javassist.util.proxy.RuntimeSupport")
                        ,TypeReference.of("org.apache.ibatis.javassist.util.proxy.ProxyFactory")),
                builder -> builder.onReachableType(TypeReference.of("org.apache.ibatis.executor.loader.javassist.JavassistProxyFactory")));
        // java的项目99%的情况都会有slf4j
        hints.reflection().registerType(TypeReference.of("org.apache.ibatis.logging.slf4j.Slf4jImpl"),
                builder -> builder.onReachableType(TypeReference.of("org.apache.ibatis.logging.LogFactory")));
        hints.reflection().registerType(TypeReference.of("org.apache.ibatis.cache.impl.PerpetualCache"),
                builder -> builder.onReachableType(TypeReference.of("org.apache.ibatis.mapping.CacheBuilder"))
                        .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE));
        hints.reflection().registerTypes(List.of(TypeReference.of("org.apache.ibatis.cache.decorators.FifoCache"),
                        TypeReference.of("org.apache.ibatis.cache.decorators.LruCache"),
                        TypeReference.of("org.apache.ibatis.cache.decorators.SoftCache"),
                        TypeReference.of("org.apache.ibatis.cache.decorators.WeakCache")),
                builder -> builder.onReachableType(TypeReference.of("org.apache.ibatis.mapping.CacheBuilder"))
                        .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE)
                        .withMethod("setSize", List.of(TypeReference.of(Integer.TYPE)), ExecutableMode.INVOKE));
        hints.reflection().registerTypes(List.of(TypeReference.of("java.util.ArrayList"), TypeReference.of("java.util.HashMap"),
                        TypeReference.of("java.util.TreeSet"), TypeReference.of("java.util.HashSet")),
                builder -> builder.onReachableType(TypeReference.of("org.apache.ibatis.reflection.factory.DefaultObjectFactory"))
                        .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE));
        hints.reflection().registerType(TypeReference.of("org.mybatis.spring.SqlSessionFactoryBean"),
                builder -> builder.onReachableType(TypeReference.of("org.mybatis.spring.SqlSessionFactoryBean"))
                        .withConstructor(Collections.emptyList(), ExecutableMode.INVOKE));
        aotUtils.runWithIgnoreIllegalArgument(() -> {
            try {
                aotUtils.registerPattern(aotUtils.findResources("org/apache/ibatis/builder/xml",
                        name -> name.endsWith(".dtd") || name.endsWith(".xsd")).toArray(EMPTY_STRING_ARRAY));
            } catch (IOException ignored) {}
        });
    }

    private void jedis(AotUtils aotUtils) {
        var jedis = aotUtils.loadClass("redis.clients.jedis.commands.DatabasePipelineCommands");
        if (jedis != null) {
            aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().proxies().registerJdkProxy(builder -> builder
                    .onReachableType(TypeReference.of(jedis))
                    .proxiedInterfaces(
                            TypeReference.of(jedis),
                            TypeReference.of("java.io.Closeable"),
                            TypeReference.of("redis.clients.jedis.commands.PipelineCommands"),
                            TypeReference.of("redis.clients.jedis.commands.PipelineBinaryCommands"),
                            TypeReference.of("redis.clients.jedis.commands.RedisModulePipelineCommands"),
                            TypeReference.of("org.springframework.data.redis.connection.jedis.JedisInvoker$ResponseCommands"),
                            TypeReference.of("org.springframework.aop.SpringProxy"),
                            TypeReference.of("org.springframework.aop.framework.Advised"),
                            TypeReference.of("org.springframework.core.DecoratingProxy"))));
            aotUtils.registerPattern(TypeReference.of("redis.clients.jedis.JedisMetaInfo"), "redis/clients/jedis/pom.properties");
        }
    }

    private void maxmind(AotUtils aotUtils) {
        var metadata = aotUtils.loadClass("com.maxmind.db.Metadata");
        if (metadata != null) {
            aotUtils.runWithIgnoreIllegalArgument(() -> aotUtils.hints().reflection().registerType(metadata,
                    builder -> builder.onReachableType(TypeReference.of("com.maxmind.db.Reader"))
                            .withMembers(MemberCategory.INVOKE_DECLARED_CONSTRUCTORS)));
        }
    }

}
