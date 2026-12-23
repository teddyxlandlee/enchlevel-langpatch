package xland.mcmod.enchlevellangpatch.mixin.ext;

import com.google.common.collect.ImmutableSet;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;

public class BypassNonReplaceablePrefixes implements AsmExtension<ClassNode> {
    private static final String FIELD_NAME = "NON_REPLACEABLE_PREFIXES";
    private static final String DISABLE_PROPERTY = "langpatch.asm.dontBypassNonReplaceablePrefixes";
    private static final Logger LOGGER = LogManager.getLogger(BypassNonReplaceablePrefixes.class);
    private static final String IMPL_CLASS = "xland/mcmod/enchlevellangpatch/impl/NonReplaceablePrefixHook";

    @Override
    public boolean applyPatch(ClassNode classNode) {
        if (Boolean.getBoolean(DISABLE_PROPERTY)) return false;

        if (classNode.fields.stream().noneMatch(f -> FIELD_NAME.equals(f.name) && "Ljava/util/Set;".equals(f.desc) && Modifier.isStatic(f.access))) {
            // Do not probe
            return false;
        }
        final String ownerName = classNode.name;
        LOGGER.debug("Found {} in class {}", FIELD_NAME, ownerName);

        classNode.methods.stream()
                .filter(m -> "loadFrom".equals(m.name) && Modifier.isStatic(m.access) && Type.getReturnType(m.desc).equals(Type.getObjectType(classNode.name)))
                .forEach(m -> {
                    LOGGER.debug("Patching method {}{} - inserting reset() call", m.name, m.desc);
                    m.instructions.insert(new MethodInsnNode(Opcodes.INVOKESTATIC, IMPL_CLASS, "reset", "()V", false));
                });
        boolean[] injected = new boolean[1];

        classNode.methods.forEach(m -> {
            AbstractInsnNode node= m.instructions.getFirst();
            for (; node != null; node = node.getNext()) {
                if (node.getOpcode() == Opcodes.GETSTATIC) {
                    FieldInsnNode fieldInsnNode = (FieldInsnNode) node;
                    if (Objects.equals(ownerName, fieldInsnNode.owner) && FIELD_NAME.equals(fieldInsnNode.name) && "Ljava/util/Set;".equals(fieldInsnNode.desc)) {
                        break;
                    }
                }
            }
            if (node == null) return;
            LOGGER.debug("Found GETSTATIC {}", FIELD_NAME);

            for (; node != null; node = node.getNext()) {
                if (node.getOpcode() == Opcodes.INVOKEINTERFACE) {
                    assert node instanceof MethodInsnNode;
                    MethodInsnNode methodInsnNode = (MethodInsnNode) node;
                    if ("java/util/stream/Stream".equals(methodInsnNode.owner) && "noneMatch".equals(methodInsnNode.name) && "(Ljava/util/function/Predicate;)Z".equals(methodInsnNode.desc)) {
                        break;
                    }
                }
            }
            if (node == null) return;
            LOGGER.debug("Found Stream.noneMatch()");
            LabelNode noneMatchLabel = new LabelNode();
            m.instructions.insert(node, noneMatchLabel);
            m.instructions.insert(noneMatchLabel, new FrameNode(Opcodes.F_SAME1, -1, null, 1, new Object[]{Opcodes.INTEGER}));

            for (; node != null; node = node.getNext()) {
                if (node instanceof MethodInsnNode && node.getOpcode() != Opcodes.INVOKESTATIC) {
                    MethodInsnNode methodInsnNode = (MethodInsnNode) node;
                    if ("org/slf4j/Logger".equals(methodInsnNode.owner) || "org/apache/logging/log4j/Logger".equals(methodInsnNode.owner)) {
                        final int firstStringArgIndex;
                        final Type[] ownerAndArgTypes;
                        {
                            Type[] argTypes = Type.getArgumentTypes(methodInsnNode.desc);
                            int firstStringArg = -1;
                            for (int i = 0; i < argTypes.length; i++) {
                                if ("Ljava/lang/String;".equals(argTypes[i].getDescriptor())) {
                                    firstStringArg = i;
                                    break;
                                }
                            }
                            if (firstStringArg == -1) {
                                LOGGER.error("Malformed Logger call: {}.{}{}", methodInsnNode.owner, methodInsnNode.name, methodInsnNode.desc);
                                return;
                            }
                            firstStringArgIndex = firstStringArg;
                            LOGGER.debug("Found Logger call");

                            ownerAndArgTypes = new Type[argTypes.length + 1];
                            ownerAndArgTypes[0] = Type.getObjectType(methodInsnNode.owner);
                            System.arraycopy(argTypes, 0, ownerAndArgTypes, 1, argTypes.length);
                        }
                        final Type returnType = Type.getReturnType(methodInsnNode.desc);

                        InsnList list = new InsnList();
                        {
                            LabelNode disabledPathNode = new LabelNode();
                            list.add(new MethodInsnNode(
                                    Opcodes.INVOKESTATIC, IMPL_CLASS, "isDisabled", "()Z", false
                            ));
                            list.add(new JumpInsnNode(Opcodes.IFNE, disabledPathNode));   // jump when isDisabled == true
                            list.add(new InvokeDynamicInsnNode(
                                    LOG_METHODS_TO_DOWNGRADE.contains(methodInsnNode.name) ? "info" : methodInsnNode.name,
                                    Type.getMethodDescriptor(returnType, ownerAndArgTypes),
                                    new Handle(
                                            Opcodes.H_INVOKESTATIC,
                                            IMPL_CLASS, "hackLogTemplate", "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;ILjava/lang/invoke/MethodHandle;)Ljava/lang/invoke/CallSite;",
                                            false
                                    ),
                                    // args
                                    firstStringArgIndex,
                                    new Handle(
                                            Opcodes.H_INVOKESTATIC,
                                            IMPL_CLASS, "defaultHack", "(Ljava/lang/String;)Ljava/lang/String;",
                                            false
                                    )
                            ));
                            // if the Logger method returns non-void value, we must pop them in case stack frame mismatch
                            list.add(new InsnNode(getPopInstruction(returnType)));
                            list.add(new InsnNode(Opcodes.ICONST_1));   // noneMatch = true, pretend to bypass blacklist
                            list.add(new JumpInsnNode(Opcodes.GOTO, noneMatchLabel));
                            list.add(disabledPathNode);
                            // we actually do not need to compute frames on our own, but let's do it anyway
                            {
                                Type[] argumentTypes = Type.getArgumentTypes(m.desc);
                                list.add(new FrameNode(
                                        Opcodes.F_FULL,
                                        argumentTypes.length, toFrameElements(argumentTypes),
                                        ownerAndArgTypes.length, toFrameElements(ownerAndArgTypes)
                                ));
                            }
                        }
                        m.instructions.insertBefore(methodInsnNode, list);
                        injected[0] = true;
                        return; // actually redundant because node.next is already null
                    }
                }
            }
        });
        return injected[0];
    }

    private static final Set<String> LOG_METHODS_TO_DOWNGRADE = ImmutableSet.of(
            "warn", "warning", "error", "fatal"
    );

    private static int getPopInstruction(Type type) {
        switch (type.getSize()) {
            case 1:
                return Opcodes.POP;
            case 2:
                return Opcodes.POP2;
            case 0:
            default:
                return Opcodes.NOP;
        }
    }

    private static Object[] toFrameElements(Type[] types) {
        return Arrays.stream(types).map(t -> {
            switch (t.getSort()) {
                case Type.OBJECT:
                case Type.ARRAY:
                    return t.getInternalName();
                case Type.BOOLEAN:
                case Type.CHAR:
                case Type.BYTE:
                case Type.SHORT:
                case Type.INT:
                    return Opcodes.INTEGER;
                case Type.FLOAT:
                    return Opcodes.FLOAT;
                case Type.LONG:
                    return Opcodes.LONG;
                case Type.DOUBLE:
                    return Opcodes.DOUBLE;
                default:
                    // VOID, METHOD
                    throw new IllegalArgumentException("VOID or METHOD should not be on stacks/locals");
            }
        }).toArray();
    }
}
