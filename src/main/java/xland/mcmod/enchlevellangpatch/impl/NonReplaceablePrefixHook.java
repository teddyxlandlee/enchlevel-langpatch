package xland.mcmod.enchlevellangpatch.impl;

import com.google.common.base.Preconditions;

import java.lang.invoke.*;

@AsmHook.AsmEntrypoint
public final class NonReplaceablePrefixHook {
    private NonReplaceablePrefixHook() {}

    public static final String PROPERTY_NAME = "langpatch.runtime.dontBypassNonReplaceablePrefixes";
    private static volatile boolean disabled;

    static {
        reset();
    }

    @AsmHook.AsmEntrypoint
    public static boolean isDisabled() {
        return disabled;
    }

    @AsmHook.AsmEntrypoint
    public static void reset() {
        disabled = Boolean.getBoolean(PROPERTY_NAME);
    }

    /**
     * @param lookup the lookup used to find the logger target method
     * @param name name of target method, e.g. {@code info}
     * @param methodType type of the original log method, including the logger as parameter 0;
     *                   the target type replaces the parameter at {@code stringParamIndex}
     *                   with {@code String}, the return type of {@code logMessageHack}
     * @param stringParamIndex e.g. {@code 0} for {@code info(String, ...)}, {@code 1} for {@code info(Marker, String, ...)}
     * @param logMessageHack filters log message template, the return value of which is used as final message template
     */
    @AsmHook.AsmEntrypoint
    public static CallSite hackLogTemplate(
            MethodHandles.Lookup lookup, String name, MethodType methodType,
            int stringParamIndex, MethodHandle logMessageHack
    ) throws NoSuchMethodException, IllegalAccessException {
        Preconditions.checkPositionIndex(stringParamIndex, methodType.parameterCount() - 1);
        Preconditions.checkArgument(
                methodType.parameterCount() >= stringParamIndex + 2,
                "Require parameter count >= %s + 2, got method type %s",
                stringParamIndex, methodType
        );
        Preconditions.checkArgument(
                logMessageHack.type().returnType() == String.class, "logMessageHack should return String, got %s", logMessageHack
        );
        final Class<?> logMessageHackSourceType = methodType.parameterType(stringParamIndex + 1);
        Preconditions.checkArgument(
                logMessageHack.type().parameterCount() == 1 && logMessageHack.type().parameterType(0).isAssignableFrom(logMessageHackSourceType),
                "logMessageHack must accept values of the original log template type (%s) as its only parameter, got %s",
                logMessageHackSourceType, logMessageHack
        );

        final Class<?> loggerClass = methodType.parameterType(0);
        final MethodType targetType = methodType.dropParameterTypes(0, 1).changeParameterType(stringParamIndex, String.class);

        final MethodHandle handle = lookup.findVirtual(loggerClass, name, targetType);
        final MethodHandle filteredMethod = MethodHandles.filterArguments(handle, stringParamIndex + 1, logMessageHack);
        return new ConstantCallSite(filteredMethod);
    }

    @AsmHook.AsmEntrypoint
    public static String defaultHack(String original) {
        return "Suppressed key filtering (original message: `" + original + "`)";
    }
}
