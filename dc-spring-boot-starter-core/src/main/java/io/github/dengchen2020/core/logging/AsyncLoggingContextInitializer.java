package io.github.dengchen2020.core.logging;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.FileAppender;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;

import java.time.Duration;

/**
 * 启用异步日志
 * @author xiaochen
 * @since 2026/12/11
 */
public final class AsyncLoggingContextInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext applicationContext) {
        var environment = applicationContext.getEnvironment();
        if (!environment.getProperty("dc.logback.async.enabled", Boolean.class, false)) return;
        if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext loggerContext)) return;
        var properties = loadProperties(environment);
        var logger = loggerContext.getLogger(LoggingSystem.ROOT_LOGGER_NAME);
        var it = logger.iteratorForAppenders();
        while (it.hasNext()) {
            var appender = it.next();
            if (appender instanceof ConsoleAppender || appender instanceof FileAppender) {
                var asyncAppender = properties.isDiscardingIncludeInfo() ? new AsyncAppender() : new DcAsyncAppender();
                asyncAppender.setName(appender.getName());
                asyncAppender.setContext(appender.getContext());
                asyncAppender.addAppender(appender);
                asyncAppender.setQueueSize(properties.getQueueSize());
                asyncAppender.setDiscardingThreshold(properties.getDiscardingThreshold());
                asyncAppender.setMaxFlushTime((int) properties.getMaxFlushTime().toMillis());
                asyncAppender.start();
                logger.addAppender(asyncAppender);
                logger.detachAppender(appender);
            }
        }
    }

    private static LogbackProperties loadProperties(Environment environment) {
        var properties = new LogbackProperties();
        var queueSize = environment.getProperty("dc.logback.async.queue-size", Integer.class);
        if (queueSize != null) properties.setQueueSize(queueSize);
        var discardingThreshold = environment.getProperty("dc.logback.async.discarding-threshold", Integer.class);
        if (discardingThreshold != null) properties.setDiscardingThreshold(discardingThreshold);
        var discardingIncludeInfo = environment.getProperty("dc.logback.async.discarding-include-info", Boolean.class);
        if (discardingIncludeInfo != null) properties.setDiscardingIncludeInfo(discardingIncludeInfo);
        var maxFlushTime = environment.getProperty("dc.logback.async.max-flush-time", Duration.class);
        if (maxFlushTime != null) properties.setMaxFlushTime(maxFlushTime);
        return properties;
    }

    /**
     * 原有的实现在缓冲区满时会丢弃INFO级别的日志，将其重写为不包含INFO级别的日志。
     */
    static final class DcAsyncAppender extends AsyncAppender {

        @Override
        protected boolean isDiscardable(ILoggingEvent event) {
            return event.getLevel().toInt() < Level.INFO_INT;
        }
    }

}
