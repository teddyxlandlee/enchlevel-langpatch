package xland.mcmod.enchlevellangpatch.mixin.ext;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.lang.reflect.Modifier;
import java.util.Objects;

public class BypassNonReplaceablePrefixes implements AsmExtension<ClassNode> {
    private static final String FIELD_NAME = "NON_REPLACEABLE_PREFIXES";
    private static final String DISABLE_PROPERTY = "langpatch.asm.dontBypassNonReplaceablePrefixes";
    private static final String IMPL_CLASS = "xland/mcmod/enchlevellangpatch/impl/ext/NonReplaceablePrefixesHook";
    private static final Logger LOGGER = LogManager.getLogger(BypassNonReplaceablePrefixes.class);
    private static final Type STRING_TYPE = Type.getType(String.class);

    @Override
    public void accept(ClassNode classNode) {
        if (Boolean.getBoolean(DISABLE_PROPERTY)) return;

        if (classNode.fields.stream().noneMatch(f -> FIELD_NAME.equals(f.name) && "Ljava/util/Set;".equals(f.desc) && Modifier.isStatic(f.access))) {
            // Do not probe
            return;
        }
        final String ownerName = classNode.name;
        LOGGER.debug("Found {} in class {}", FIELD_NAME, ownerName);

        boolean[] patched = new boolean[1];

        classNode.methods.forEach(m -> {
            AbstractInsnNode node;
            for (node = m.instructions.getFirst(); node != null; node = node.getNext()) {
                if (node.getOpcode() == Opcodes.INVOKEVIRTUAL && node instanceof MethodInsnNode) {
                    MethodInsnNode methodNode = (MethodInsnNode) node;
                    if ("net/minecraft/locale/DeprecatedTranslationsInfo".equals(methodNode.owner) && "applyToMap".equals(methodNode.name) && "(Ljava/util/Map;)V".equals(methodNode.desc)) {
                        break;
                    }
                }
            }
            if (node == null) return;
            // insert execute(Map)V; add try-finally with cleanup()V [*return; catch-all]

            // catch-all:
            final LabelNode nodeCatchEnd = new LabelNode();
            final LabelNode nodeCodeStart = new LabelNode();
            final LabelNode nodeCatchStart = new LabelNode();
            m.instructions.insert(nodeCodeStart);
            {
                final InsnList catchBlock = new InsnList();
                catchBlock.add(nodeCatchStart);
                catchBlock.add(new MethodInsnNode(Opcodes.INVOKESTATIC, IMPL_CLASS, "cleanup", "()V", false));
                catchBlock.add(new InsnNode(Opcodes.ATHROW));
                catchBlock.add(nodeCatchEnd);

                m.tryCatchBlocks.add(new TryCatchBlockNode(nodeCodeStart, nodeCatchEnd, nodeCatchStart, null));
                m.instructions.add(catchBlock);
            }

            // execute
            m.instructions.insertBefore(node, new InsnNode(Opcodes.DUP));
            m.instructions.insertBefore(node, new MethodInsnNode(Opcodes.INVOKESTATIC, IMPL_CLASS, "execute", "(Ljava/util/Map;)V", false));

            // *return
            for (node = m.instructions.getFirst(); node != null; node = node.getNext()) {
                if (isOpcodeReturn(node.getOpcode())) {
                    m.instructions.insertBefore(node, new MethodInsnNode(Opcodes.INVOKESTATIC, IMPL_CLASS, "cleanup", "()V", false));
                }
            }
            patched[0] = true;
        });

        if (!patched[0]) {
            LOGGER.warn("Guards not patched");
            return;
        }

        patched[0] = false;

        classNode.methods.forEach(m -> {
            if ((m.access & Opcodes.ACC_SYNTHETIC) == 0) return;

            // check if last two arguments are key and value
            final int keySlot;
            {
                Type methodType = Type.getMethodType(m.desc);
                Type[] argumentTypes = methodType.getArgumentTypes();
                if (argumentTypes.length < 2 || !STRING_TYPE.equals(argumentTypes[argumentTypes.length - 2]) || !STRING_TYPE.equals(argumentTypes[argumentTypes.length - 1])) {
                    return;
                }
                int keySlot0 = argumentTypes.length - 2;
                if ((m.access & Opcodes.ACC_STATIC) == 0) {
                    // non-static
                    keySlot0++;
                }
                keySlot = keySlot0;
            }

            AbstractInsnNode node;
            // find GETSTATIC the Set
            for (node = m.instructions.getFirst(); node != null; node = node.getNext()) {
                if (node.getOpcode() == Opcodes.GETSTATIC) {
                    FieldInsnNode fieldNode = (FieldInsnNode) node;
                    if (Objects.equals(ownerName, fieldNode.owner) && FIELD_NAME.equals(fieldNode.name) && "Ljava/util/Set;".equals(fieldNode.desc)) {
                        break;
                    }
                }
            }
            if (node == null) return;

            // find Stream::noneMatch
            for (; node != null; node = node.getNext()) {
                if (node.getOpcode() == Opcodes.INVOKEINTERFACE && node instanceof MethodInsnNode) {
                    MethodInsnNode methodNode = (MethodInsnNode) node;
                    if ("java/util/stream/Stream".equals(methodNode.owner) && "noneMatch".equals(methodNode.name) && "(Ljava/util/function/Predicate;)Z".equals(methodNode.desc)) {
                        break;
                    }
                }
            }
            if (node == null) return;
            final AbstractInsnNode noneMatch = node;

            // find Logger invocation
            InvokeDynamicInsnNode indyNode = null;
            for (; node != null; node = node.getNext()) {
                if (node.getOpcode() == Opcodes.INVOKEINTERFACE && node instanceof MethodInsnNode) {
                    MethodInsnNode methodNode = (MethodInsnNode) node;
                    // must be any of them
                    if (!"org/apache/logging/log4j/Logger".equals(methodNode.owner) && !"org/slf4j/Logger".equals(methodNode.owner)) {
                        continue;
                    }
                    // must return void
                    if (!methodNode.desc.endsWith("V")) continue;

                    final String methodName = methodNode.name;
                    final String methodType;
                    {
                        Type[] originalArgumentTypes = Type.getArgumentTypes(methodNode.desc);
                        final Type returnType = Type.getReturnType(methodNode.desc);
                        final Type[] argumentTypes = new Type[originalArgumentTypes.length + 2];

                        argumentTypes[originalArgumentTypes.length + 1] = STRING_TYPE;
                        argumentTypes[0] = Type.getObjectType(methodNode.owner);
                        System.arraycopy(originalArgumentTypes, 0, argumentTypes, 1, originalArgumentTypes.length);
                        methodType = Type.getMethodDescriptor(returnType, argumentTypes);
                    }
                    indyNode = new InvokeDynamicInsnNode(
                            methodName, methodType,
                            new Handle(Opcodes.H_INVOKESTATIC, IMPL_CLASS, "defer", "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false)
                    );

                    break;

                }
            }

            if (node == null) return;
            Objects.requireNonNull(indyNode);
            AbstractInsnNode log = node;

            // Now we have:
            // * int `keySlot`, `valueSlot`
            // * Node `noneMatch (Predicate)Z`, `log (...)?`
            // * UnboundNode indyNode

            LabelNode postNoneMatch = new LabelNode();
            m.instructions.insert(noneMatch, postNoneMatch);

            // replace log invocation
            {
                InsnList list = new InsnList();
                list.add(new VarInsnNode(Opcodes.ALOAD, keySlot));
                list.add(indyNode);
                list.add(new InsnNode(Opcodes.ICONST_1));   // noneMatch := true
                list.add(new JumpInsnNode(Opcodes.GOTO, postNoneMatch));    // let it put

                m.instructions.insert(log, list);
                m.instructions.remove(log);
            }
            patched[0] = true;
        });

        if (!patched[0]) {
            LOGGER.warn("Not patched");
        }
    }

    private static boolean isOpcodeReturn(int opcode) {
        switch (opcode) {
            case Opcodes.RETURN:
            case Opcodes.IRETURN:
            case Opcodes.LRETURN:
            case Opcodes.FRETURN:
            case Opcodes.DRETURN:
            case Opcodes.ARETURN:
                return true;
            default:
                return false;
        }
    }
}
