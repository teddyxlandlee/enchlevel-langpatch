package xland.mcmod.enchlevellangpatch.mixin.ext;

import org.jetbrains.annotations.ApiStatus;

import java.util.function.Supplier;

@FunctionalInterface
@ApiStatus.Experimental
public interface AsmExtension<T> {
    boolean applyPatch(T target);

    static <T> boolean applyFails(T target, boolean condition, Supplier<? extends AsmExtension<T>> patch) {
        if (!condition) return false;
        return !patch.get().applyPatch(target);
    }
}
