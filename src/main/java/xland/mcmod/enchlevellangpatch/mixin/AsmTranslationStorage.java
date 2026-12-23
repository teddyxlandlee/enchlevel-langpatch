package xland.mcmod.enchlevellangpatch.mixin;

import com.google.common.base.MoreObjects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import xland.mcmod.enchlevellangpatch.mixin.ext.AsmExtension;

import java.util.*;

public final class AsmTranslationStorage implements AsmExtension<MethodNode> {
    private final String thisClassName;
    private final String storageViewFieldName;
    private static final String hookMethodName = "langPatchHookWithFallback";
    private static final String hookMethodDesc = "(Ljava/lang/String;Ljava/util/Map;Ljava/lang/String;)Ljava/lang/String;";
    private final boolean appliesPreCallUnmodifiableWrap;

    public AsmTranslationStorage(@NotNull String thisClassName, @NotNull String storageViewFieldName, boolean appliesPreCallUnmodifiableWrap) {
        this.thisClassName = thisClassName.replace('.', '/');
        this.storageViewFieldName = Objects.requireNonNull(storageViewFieldName);
        this.appliesPreCallUnmodifiableWrap = appliesPreCallUnmodifiableWrap;
    }

    @Override
    @Contract("_ -> true")
    public boolean applyPatch(MethodNode m) {
        InsnList insnList = new InsnList();
        LabelNode L_ifNull = new LabelNode();

        insnList.add(new VarInsnNode(Opcodes.ALOAD, 1));        // key
        insnList.add(new VarInsnNode(Opcodes.ALOAD, 0));
        insnList.add(new FieldInsnNode(Opcodes.GETFIELD, thisClassName, storageViewFieldName, "Ljava/util/Map;"));
        if (appliesPreCallUnmodifiableWrap) {
            // this is the fallback when putField patch fails,
            // or we just can't be bothered to create a new field
            insnList.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/util/Collections", "unmodifiableMap", "(Ljava/util/Map;)Ljava/util/Map;", false));
        }
        insnList.add(new VarInsnNode(Opcodes.ALOAD, 2));        // fallback
        insnList.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK_CLASS, hookMethodName, hookMethodDesc, false));

        insnList.add(new InsnNode(Opcodes.DUP));
        insnList.add(new JumpInsnNode(Opcodes.IFNULL, L_ifNull));
        // nonnull - redirected
        insnList.add(new InsnNode(Opcodes.ARETURN));
        // null - no replacement
        insnList.add(L_ifNull);
        insnList.add(new FrameNode(Opcodes.F_SAME1, -1, null, 1, new Object[]{"java/lang/String"}));
        insnList.add(new InsnNode(Opcodes.POP));

        // insert insnList to the head
        m.instructions.insert(insnList);

        return true;
    }

    @Override
    public String toString() {
        return MoreObjects.toStringHelper("AsmTranslationStorage")
                .add("thisClassName", thisClassName)
                .add("storageViewFieldName", storageViewFieldName)
                .add("appliesFallback", true)
                .add("appliesPreCallUnmodifiableWrap", appliesPreCallUnmodifiableWrap)
                .toString();
    }

    public static final String HOOK_CLASS = "xland/mcmod/enchlevellangpatch/impl/AsmHook";
}
