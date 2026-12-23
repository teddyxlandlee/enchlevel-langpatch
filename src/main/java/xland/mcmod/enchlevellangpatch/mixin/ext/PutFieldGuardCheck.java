package xland.mcmod.enchlevellangpatch.mixin.ext;

import com.google.common.base.Preconditions;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import xland.mcmod.enchlevellangpatch.mixin.AsmTranslationStorage;

import java.util.*;

public record PutFieldGuardCheck(String thisClassName) implements AsmExtension<ClassNode> {
    public static final String sourceFieldName = "storage";
    public static final String viewFieldName = "019ce1c8-e8f3-7231-b2bc-062dc83b1c42";

    @Override
    public boolean applyPatch(ClassNode target) {
        final Iterator<MethodNode> constructors = target.methods.stream()
                .filter(m -> "<init>".equals(m.name))
                .iterator();
        if (!constructors.hasNext()) return false;

        target.visitField(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC | Opcodes.ACC_FINAL,
                viewFieldName, "Ljava/util/Map;", null, null
        );

        boolean injected = false;
        while (constructors.hasNext()) {
            injected |= applyPutFieldGuardCheck(constructors.next());
        }
        return injected;
    }

    private boolean applyPutFieldGuardCheck(MethodNode m) {
        boolean injected = false;
        for (AbstractInsnNode node = m.instructions.getFirst(); node != null; node = node.getNext()) {
            if (node.getOpcode() == Opcodes.PUTFIELD) {     // implicitly instanceof FieldInsnNode
                FieldInsnNode fieldNode = (FieldInsnNode) node;
                if (Objects.equals(sourceFieldName, fieldNode.name)) {
                    if (!"Ljava/util/Map;".equals(fieldNode.desc)) {
                        throw new IllegalArgumentException("Unsupported storage field: " + fieldNode.desc);
                    }
                    final String owner = fieldNode.owner;
                    Preconditions.checkState(Objects.equals(owner, thisClassName), "storage::owner != this. Should not happen");

                    InsnList list = new InsnList();
                    list.add(new InsnNode(Opcodes.DUP2));   // [this] | [storage]
                    list.add(new MethodInsnNode(
                            Opcodes.INVOKESTATIC, AsmTranslationStorage.HOOK_CLASS,
                            "toUnmodifiableMap", "(Ljava/util/Map;)Ljava/util/Map;", false
                    ));
                    list.add(new FieldInsnNode(Opcodes.PUTFIELD, owner, viewFieldName, "Ljava/util/Map;"));
                    m.instructions.insertBefore(fieldNode, list);

                    m.maxStack = Math.max(4, m.maxStack);
                    injected = true;
                }
            }
        }
        return injected;
    }
}
