package com.dong.flourshop.common.trace;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 有界异步线程池配置。
 */
@ConfigurationProperties("flour.trace.async")
public class TraceAsyncProperties {
    private boolean enabled = true;
    private int corePoolSize = 4;
    private int maxPoolSize = 16;
    private int queueCapacity = 256;
    private int awaitTerminationSeconds = 20;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public int getCorePoolSize() { return corePoolSize; }
    public void setCorePoolSize(int corePoolSize) { this.corePoolSize = corePoolSize; }
    public int getMaxPoolSize() { return maxPoolSize; }
    public void setMaxPoolSize(int maxPoolSize) { this.maxPoolSize = maxPoolSize; }
    public int getQueueCapacity() { return queueCapacity; }
    public void setQueueCapacity(int queueCapacity) { this.queueCapacity = queueCapacity; }
    public int getAwaitTerminationSeconds() { return awaitTerminationSeconds; }
    public void setAwaitTerminationSeconds(int awaitTerminationSeconds) { this.awaitTerminationSeconds = awaitTerminationSeconds; }
}
