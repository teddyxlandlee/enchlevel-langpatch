package xland.mcmod.enchlevellangpatch.mixin.ext;

import com.google.common.base.MoreObjects;
import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableMap;
import org.jetbrains.annotations.ApiStatus;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;
import xland.mcmod.enchlevellangpatch.mixin.AsmTranslationStorage;

import java.lang.invoke.CallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Stream;

public class PutFieldGuardCheck implements AsmExtension<MethodNode> {
    private final String thisClassName;
    private final String viewFieldName;

    public PutFieldGuardCheck(String thisClassName, String viewFieldName) {
        this.thisClassName = thisClassName;
        this.viewFieldName = viewFieldName;
    }

    @Override
    public boolean applyPatch(MethodNode target) {
        return applyPutFieldGuardCheck(target, thisClassName, viewFieldName);
    }

    @ApiStatus.Obsolete // will be made private
    public static boolean applyPutFieldGuardCheck(MethodNode m, String thisClassName, String viewFieldName) {
        final Handle bootstrapMethod = new Handle(
                Opcodes.H_INVOKESTATIC, AsmTranslationStorage.HOOK_CLASS, "makeUnmodifiableView",
                Type.getMethodDescriptor(
                        Type.getType(CallSite.class),
                        Type.getType(MethodHandles.Lookup.class), Type.getType(String.class), Type.getType(MethodType.class),
                        Type.getType(MethodHandle.class), Type.getType(Object[].class)
                ), false
        );
        final Type typeMap = Type.getType(Map.class);
        final Type typeImmutableMap = Type.getType(ImmutableMap.class);
        final List<? /*extends ConstantDesc*/> unmodifiableFilters = Arrays.asList(
                // Map.copyOf(Map) : Map
                new Handle(Opcodes.H_INVOKESTATIC, typeMap.getInternalName(), "copyOf", Type.getMethodDescriptor(typeMap, typeMap), true),
                // instanceof ImmutableMap, ImmutableSortedMap
                typeImmutableMap,
                // instanceof Collections.Unmodifiable[*]Map
                new Handle(Opcodes.H_INVOKESTATIC, AsmTranslationStorage.HOOK_CLASS, "isCollectionsUnmodifiable", Type.getMethodDescriptor(Type.BOOLEAN_TYPE, typeMap), false),
                // is Collections.emptyMap()
                new Handle(Opcodes.H_GETSTATIC, "java/util/Collections", "EMPTY_MAP", typeMap.getDescriptor(), false),
                // is Collections.empty[Sorted,Navigable]Map()
                new Handle(Opcodes.H_INVOKESTATIC, "java/util/Collections", "emptySortedMap", Type.getMethodDescriptor(Type.getType(SortedMap.class)), false)
                // Other circumstances will not be considered
        );
        final Handle fallbackHandle = new Handle(Opcodes.H_INVOKESTATIC, "java/util/Collections", "unmodifiableMap", Type.getMethodDescriptor(typeMap, typeMap), false);

        final Base64.Encoder base64Encoder = Base64.getUrlEncoder();

        boolean injected = false;
        for (AbstractInsnNode node = m.instructions.getFirst(); node != null; node = node.getNext()) {
            if (node.getOpcode() == Opcodes.PUTFIELD) {     // implicitly instanceof FieldInsnNode
                FieldInsnNode fieldNode = (FieldInsnNode) node;
                if ("storage".equals(fieldNode.name)) {
                    if (!typeMap.getDescriptor().equals(fieldNode.desc)) {
                        throw new IllegalArgumentException("Unsupported storage field: " + fieldNode.desc);
                    }
                    final String owner = fieldNode.owner;
                    Preconditions.checkState(Objects.equals(owner, thisClassName), "storage::owner != this. Should not happen");

                    final String errorMessage = String.format(
                            "[LangPatch] field storage:Ljava/util/Map; (invoked in constructor%1$s) should be unmodifiable, got",
                            m.desc
                    );

                    InsnList list = new InsnList();
                    list.add(new InsnNode(Opcodes.DUP2));   // [this] | [storage]
                    list.add(new InvokeDynamicInsnNode(
                            base64Encoder.encodeToString(errorMessage.getBytes(StandardCharsets.UTF_8)),
                            Type.getMethodDescriptor(typeMap, typeMap),
                            bootstrapMethod, Stream.concat(Stream.of(fallbackHandle), unmodifiableFilters.stream()).toArray()
                    ));
                    list.add(new FieldInsnNode(Opcodes.PUTFIELD, owner, viewFieldName, typeMap.getDescriptor()));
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
                .add("viewFieldName", viewFieldName)
                .toString();
    }
}
