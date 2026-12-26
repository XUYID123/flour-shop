package com.dong.flourshop.common.logging;

import com.dong.flourshop.common.auth.AuthIdentity;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.trace.TraceContext;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.SimpleEvaluationContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.concurrent.CompletionStage;
import java.util.concurrent.Future;

/**
 * 外包事务拦截器的业务日志切面：感知事务提交/回滚后再记录最终结果。
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 100)
public class BizLogAspect {
    private static final Logger log = LoggerFactory.getLogger(BizLogAspect.class);
    private final SpelExpressionParser parser = new SpelExpressionParser();

    @Around("@annotation(spec)")
    public Object around(ProceedingJoinPoint point, BizLog spec) throws Throwable {
        Class<?> type = ((MethodSignature) point.getSignature()).getReturnType();
        if (Future.class.isAssignableFrom(type) || CompletionStage.class.isAssignableFrom(type)) {
            throw new IllegalStateException("@BizLog supports synchronous Service methods only");
        }
        if (spec.level() == BizLog.Level.DEBUG && !log.isDebugEnabled()) {
            return point.proceed();
        }
        long start = System.nanoTime();
        String trace = MDC.get(TraceContext.MDC_KEY);
        String user = "-";
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            user = AuthIdentity.current(attrs.getRequest()).map(id -> LogValues.safe(id.userId())).orElse("-");
        }
        final String actor = user;
        Object result;
        try {
            result = point.proceed();
        } catch (Throwable failure) {
            String code = failure instanceof BusinessException b ? b.getBusinessCode() : "INTERNAL_ERROR";
            String outcome = failure instanceof BusinessException b && b.getCode() < 500 ? "REJECTED" : "FAILED";
            emit(spec, id(spec, point.getArgs(), null), actor, trace, start, outcome, code);
            throw failure;
        }
        String businessId = id(spec, point.getArgs(), result);
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    String outcome = status == STATUS_COMMITTED ? "SUCCESS"
                            : status == STATUS_ROLLED_BACK ? "ROLLED_BACK" : "UNKNOWN";
                    emit(spec, businessId, actor, trace, start, outcome, "-");
                }
            });
        } else {
            emit(spec, businessId, actor, trace, start, "SUCCESS", "-");
        }
        return result;
    }

    private String id(BizLog spec, Object[] args, Object result) {
        if (spec.bizId().isBlank()) {
            return "-";
        }
        try {
            var context = SimpleEvaluationContext.forReadOnlyDataBinding().build();
            for (int i = 0; i < args.length; i++) {
                context.setVariable("p" + i, args[i]);
            }
            context.setVariable("result", result);
            return LogValues.safe(parser.parseExpression(spec.bizId()).getValue(context));
        } catch (RuntimeException invalid) {
            log.debug("event=BIZ_LOG_FIELD_UNAVAILABLE action={}", LogValues.safe(spec.action()));
            return "-";
        }
    }

    private void emit(BizLog spec, String id, String user, String trace, long start, String outcome, String code) {
        if (TraceContext.isValid(trace)) {
            try (var ignored = TraceContext.open(trace)) {
                write(spec, id, user, start, outcome, code);
            }
        } else {
            write(spec, id, user, start, outcome, code);
        }
    }

    private void write(BizLog spec, String id, String user, long start, String outcome, String code) {
        String format = "event=BIZ_OPERATION action={} bizId={} userId={} outcome={} code={} durationMs={}";
        Object[] values = {
                LogValues.safe(spec.action()), id, user, outcome, code, (System.nanoTime() - start) / 1_000_000
        };
        if (spec.level() == BizLog.Level.DEBUG) {
            log.debug(format, values);
        } else {
            log.info(format, values);
        }
    }
}
