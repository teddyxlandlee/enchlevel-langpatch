package xland.mcmod.enchlevellangpatch.mixin.ext;

import com.google.common.base.MoreObjects;
import com.google.common.base.Preconditions;
import org.jetbrains.annotations.ApiStatus;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import xland.mcmod.enchlevellangpatch.mixin.AsmTranslationStorage;

import java.util.*;

public class PutFieldGuardCheck implements AsmExtension<ClassNode> {
    private final String thisClassName;
    private final String sourceFieldName;
    private final String viewFieldName;
    private final boolean useComplexLogic;

    public PutFieldGuardCheck(String thisClassName, String sourceFieldName, String viewFieldName, boolean useComplexLogic) {
        this.thisClassName = thisClassName;
        this.sourceFieldName = sourceFieldName;
        this.viewFieldName = viewFieldName;
        this.useComplexLogic = useComplexLogic;
    }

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

    @ApiStatus.Obsolete // will be made private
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
                    if (useComplexLogic) {
                        list.add(new MethodInsnNode(
                                Opcodes.INVOKESTATIC, AsmTranslationStorage.HOOK_CLASS,
                                "toUnmodifiableMap", "(Ljava/util/Map;)Ljava/util/Map;", false
                        ));
                    } else {
                        list.add(new MethodInsnNode(
                                Opcodes.INVOKESTATIC, "java/util/Collections",
                                "unmodifiableMap", "(Ljava/util/Map;)Ljava/util/Map;", false
                        ));
                    }
                    list.add(new FieldInsnNode(Opcodes.PUTFIELD, owner, viewFieldName, "Ljava/util/Map;"));
                    m.instructions.insertBefore(fieldNode, list);
                    injected = true;
                }
            }
        }
        return injected;
    }

    @Override
    public String toString() {
        return MoreObjects.toStringHelper("PutFieldGuardCheck")
                .add("thisClassName", thisClassName)
                .add("sourceFieldName", sourceFieldName)
                .add("viewFieldName", viewFieldName)
                .add("useComplexLogic", useComplexLogic)
                .toString();
    }
}
