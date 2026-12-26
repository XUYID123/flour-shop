package com.dong.flourshop.common.trace;

import jakarta.servlet.DispatcherType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.EnumSet;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 装配全站请求追踪过滤器与 MDC 传播异步线程池。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TraceAsyncProperties.class)
public class TraceConfiguration {

    @Bean
    @ConditionalOnMissingBean
    MdcTaskDecorator traceMdcTaskDecorator() {
        return new MdcTaskDecorator();
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnMissingBean(name = "traceServletFilterRegistration")
    FilterRegistrationBean<TraceServletFilter> traceServletFilterRegistration() {
        var registration = new FilterRegistrationBean<>(new TraceServletFilter());
        registration.setName("traceServletFilter");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.setAsyncSupported(true);
        registration.setDispatcherTypes(EnumSet.of(DispatcherType.REQUEST, DispatcherType.ASYNC, DispatcherType.ERROR));
        registration.addUrlPatterns("/*");
        return registration;
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnProperty(prefix = "flour.trace.async", name = "enabled", havingValue = "true", matchIfMissing = true)
    @EnableAsync
    static class AsyncTracing {
        @Bean(name = {"applicationTaskExecutor", "traceTaskExecutor"})
        @ConditionalOnMissingBean(Executor.class)
        ThreadPoolTaskExecutor traceTaskExecutor(TraceAsyncProperties properties, MdcTaskDecorator decorator) {
            if (properties.getCorePoolSize() < 1 || properties.getMaxPoolSize() < properties.getCorePoolSize()
                    || properties.getQueueCapacity() < 0 || properties.getAwaitTerminationSeconds() < 0) {
                throw new IllegalArgumentException("Invalid flour.trace.async pool configuration");
            }
            var executor = new ThreadPoolTaskExecutor();
            executor.setCorePoolSize(properties.getCorePoolSize());
            executor.setMaxPoolSize(properties.getMaxPoolSize());
            executor.setQueueCapacity(properties.getQueueCapacity());
            executor.setThreadNamePrefix("trace-async-");
            executor.setTaskDecorator(decorator);
            executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
            executor.setWaitForTasksToCompleteOnShutdown(true);
            executor.setAwaitTerminationSeconds(properties.getAwaitTerminationSeconds());
            return executor;
        }
    }
}
