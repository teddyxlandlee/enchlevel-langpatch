package xland.mcmod.enchlevellangpatch.mixin.ext;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import xland.mcmod.enchlevellangpatch.mixin.AsmTranslationStorage;

import java.lang.reflect.Modifier;
import java.util.Optional;

public class TransformForgeI18n implements AsmExtension<ClassNode> {
    private static final Logger LOGGER = LogManager.getLogger(TransformForgeI18n.class);

    /*
    * Target Method:
    *    public static String getPattern(String patternName) {
    *        return i18n == null ? patternName : i18n.getOrDefault(patternName, patternName);
    *    }
    */
    @Override
    public boolean applyPatch(ClassNode classNode) {
        Optional<MethodNode> optionalMethodNode = classNode.methods.stream()
                .filter(m -> "getPattern".equals(m.name) &&
                        "(Ljava/lang/String;)Ljava/lang/String;".equals(m.desc) &&
                        Modifier.isStatic(m.access))
                .findFirst();
        if (!optionalMethodNode.isPresent()) {
            LOGGER.warn(
                    "Static method not found in class {}: String getPattern(String). Is Forge environment corrupted?",
                    classNode.name
            );
            return false;
        } else if (!Modifier.isPublic(optionalMethodNode.get().access)) {
            LOGGER.warn(
                    "Method 'String {}.getPattern(String)' is static but not public. Is Forge environment corrupted?",
                    classNode.name
            );
        }
        AbstractInsnNode node;
        for (node = optionalMethodNode.get().instructions.getFirst(); node != null; node = node.getNext()) {
            if (node.getOpcode() == Opcodes.INVOKEINTERFACE) {
                MethodInsnNode methodInsnNode = (MethodInsnNode) node;
                if ("java/util/Map".equals(methodInsnNode.owner) &&
                        "getOrDefault".equals(methodInsnNode.name) &&
                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;".equals(methodInsnNode.desc)) {
                    break;
                }
            }
        }
        if (node == null) {
            LOGGER.warn("Map.getOrDefault() invocation not found in getPattern(). Is Forge environment corrupted?");
            return false;
        }

        InsnList before = new InsnList();
        {
            // stack: [Map, String s1, String s2]
            before.add(new InsnNode(Opcodes.DUP));
            // stack: [Map, String s1, String s2, String s2]
            before.add(new InsnNode(Opcodes.DUP2_X2));
            // stack: [String s2, String s2, Map, String s1, String s2, String s2]
            before.add(new InsnNode(Opcodes.POP2));
            // stack: [String s2, String s2, Map, String s1]
            before.add(new InsnNode(Opcodes.DUP2_X2));
            // stack: [Map, String s1, String s2, String s2, Map, String s1]
            before.add(new InsnNode(Opcodes.SWAP));
            // stack: [Map, String s1, String s2, String s2, String s1, Map]
            before.add(new InsnNode(Opcodes.DUP2_X1));
            // stack: [Map, String s1, String s2, String s1, Map, String s2, String s1, Map]
            before.add(new InsnNode(Opcodes.POP2));
            // stack: [Map, String s1, String s2, String s1, Map, String s2]
            before.add(new MethodInsnNode(
                    Opcodes.INVOKESTATIC,
                    AsmTranslationStorage.HOOK_CLASS,
                    "langPatchHookWithFallback",
                    "(Ljava/lang/String;Ljava/util/Map;Ljava/lang/String;)Ljava/lang/String;",
                    false
            ));
            // stack: [Map, String s1, String s2, String? res]
            before.add(new InsnNode(Opcodes.DUP));
            final LabelNode targetToPop = new LabelNode();
            // if patched != null then skip Map.getOrDefault()
            before.add(new JumpInsnNode(Opcodes.IFNULL, targetToPop));
            // stack: [Map, String s1, String s2, String res]
            before.add(new InsnNode(Opcodes.ARETURN));
            before.add(targetToPop);
            before.add(new FrameNode(
                    Opcodes.F_FULL,
                    1, new Object[]{"java/lang/String"},    // param String patternName
                    4, new Object[]{"java/util/Map", "java/lang/String", "java/lang/String", "java/lang/Object"}
            ));
            // stack: [Map, String s1, String s2, String? null]
            before.add(new InsnNode(Opcodes.POP));
        }
        optionalMethodNode.get().instructions.insertBefore(node, before);
        optionalMethodNode.get().maxStack = Math.max(8, optionalMethodNode.get().maxStack);
        return true;
    }
}
