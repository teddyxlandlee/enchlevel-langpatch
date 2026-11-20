package xland.mcmod.enchlevellangpatch.impl.ext;

import com.google.common.base.Preconditions;
import org.apache.logging.log4j.Logger;

import java.lang.invoke.*;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class NonReplaceablePrefixesHook {
    private NonReplaceablePrefixesHook() {}

    private static final ThreadLocal<Map<String, Runnable>> WARN_MAP = ThreadLocal.withInitial(LinkedHashMap::new);
    private static final String CONF_KEY = "langpatch.conf.bypassNonReplaceablePrefixes";

    public static CallSite defer(MethodHandles.Lookup lookup, String logLevel, MethodType methodType) {
        Preconditions.checkArgument(
                methodType.returnType() == void.class &&
                        methodType.parameterCount() >= 3 &&
                        methodType.parameterType(1) == String.class &&  // log_template
                        methodType.lastParameterType() == String.class &&   // key
                        isLoggerType(lookup, methodType.parameterType(0)),
                "Requires (Logger, String, ...) -> void, got %s", methodType
        );
        // (Logger, String, Object[]) -> void
        MethodHandle logMethod;
        try {
            logMethod = lookup.findVirtual(methodType.parameterType(0), logLevel, MethodType.methodType(void.class, String.class, Object[].class));
        } catch (NoSuchMethodException | IllegalAccessException e) {
            throw new RuntimeException("Cannot find Logger::" + logLevel, e);
        }
        if (!logMethod.type().appendParameterTypes(String.class).equals(methodType)) {
            logMethod = logMethod.asFixedArity().asCollector(2, Object[].class, methodType.parameterCount() - 3);
        }
        logMethod = MethodHandles.dropArguments(logMethod, logMethod.type().parameterCount() - 1, String.class);
        logMethod = logMethod.asType(methodType);
        // (Logger, String, ..., String) -> void

        MethodHandle registerMethod = M_REGISTER.bindTo(logMethod);
        // (Object[], String) -> void
        registerMethod = registerMethod.asCollector(Object[].class, logMethod.type().parameterCount() - 1);
        // (<Object>..., String) -> void
        registerMethod = registerMethod.asType(methodType);
        return new ConstantCallSite(registerMethod);
    }

    public static void cleanup() {
        WARN_MAP.remove();
    }

    public static void execute(Map<String, String> map) {
        boolean bypass = switch (map.getOrDefault(CONF_KEY, "").toLowerCase(Locale.ROOT)) {
            case "off", "false" -> false;
            default -> true;
        };
        if (bypass) return;

        final Map<String, Runnable> warnMap = WARN_MAP.get();
        warnMap.forEach((k, hook) -> map.computeIfPresent(k, (_, _) -> {
            hook.run();
            return null;
        }));
    }

    private static boolean isLoggerType(MethodHandles.Lookup lookup, Class<?> c) {
        if (Logger.class.isAssignableFrom(c)) return true;
        try {
            if (lookup.findClass("org.slf4j.Logger").isAssignableFrom(c)) return true;
        } catch (ClassNotFoundException | IllegalAccessException _) {
        }
        return false;
    }

    private static void register(MethodHandle logMethod, Object[] args, String key) {
        logMethod = MethodHandles.insertArguments(logMethod, 0, args);
        logMethod = MethodHandles.insertArguments(logMethod, 0, key);
        Runnable r = MethodHandleProxies.asInterfaceInstance(Runnable.class, logMethod);
        WARN_MAP.get().put(key, r);
    }

    private static final MethodHandle M_REGISTER;
    static {
        try {
            M_REGISTER = MethodHandles.lookup().findStatic(NonReplaceablePrefixesHook.class, "register", MethodType.methodType(void.class, MethodHandle.class, Object[].class, String.class));
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}
