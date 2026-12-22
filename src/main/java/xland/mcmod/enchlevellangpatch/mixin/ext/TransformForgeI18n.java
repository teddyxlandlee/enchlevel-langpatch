package xland.mcmod.enchlevellangpatch.mixin.ext;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import xland.mcmod.enchlevellangpatch.mixin.AsmTranslationStorage;

import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

public class TransformForgeI18n implements AsmExtension<ClassNode> {
    private static final Logger LOGGER = LogManager.getLogger(TransformForgeI18n.class);

    /*
    * Target Method:
    * - Forge / NeoForge FancyModLoader 1.0.0~1.0.17
    *    public static String getPattern(String patternName) {
    *        return i18n == null ? patternName : i18n.getOrDefault(patternName, patternName);
    *    }
    *
    * - NeoForge FancyModLoader 2.0.0~3.0.23
    *    public static String getPattern(String patternName, Supplier<String> fallback) {
    *        if (i18n == null) return fallback.get();
    *        String translated = i18n.get(patternName);
    *        return translated == null ? fallback.get() : translated;
    *    }
    *
    * - NeoForge FancyModLoader 3.0.24+, net.neoforged.fml.i18n.FMLTranslations
    *    public static String getPattern(String patternName, Supplier<String> fallback) {
    *        String translated = I18nManager.currentLocale.get(patternName);
    *        return translated == null ? fallback.get() : translated;
    *    }
    */
    @Override
    public boolean applyPatch(ClassNode classNode) {
        final List<MethodNode> targetNodes = classNode.methods.stream()
                .filter(m -> {
                    if (!"getPattern".equals(m.name) || !Modifier.isStatic(m.access)) return false;
                    if ("(Ljava/lang/String;)Ljava/lang/String;".equals(m.desc)) return true;
                    return "(Ljava/lang/String;Ljava/util/function/Supplier;)Ljava/lang/String;".equals(m.desc);
                })
                .peek(m -> {
                    if (!Modifier.isPublic(m.access)) {
                        LOGGER.warn(
                                "Method 'String {}.getPattern(String)' is static but not public. Is Forge/Neo environment corrupted?",
                                classNode.name
                        );
                    }
                })
                .collect(Collectors.toList());
        if (targetNodes.isEmpty()) {
            LOGGER.warn(
                    "Static method not found in class {}: String getPattern(String). Is Forge/Neo environment corrupted?",
                    classNode.name
            );
            return false;
        }
        
        boolean injected = false;
        for (MethodNode m : targetNodes) {
            boolean hasSupplierParam;   // at ALOAD_1
            {
                Type[] argumentTypes = Type.getArgumentTypes(m.desc);
                hasSupplierParam = argumentTypes.length >= 2 && argumentTypes[1].getDescriptor().equals("Ljava/util/function/Supplier;");
            }

            AbstractInsnNode node;
            Boolean isGetOrDefault = null;
            for (node = m.instructions.getFirst(); node != null; node = node.getNext()) {
                if (node.getOpcode() == Opcodes.INVOKEINTERFACE) {
                    MethodInsnNode methodInsnNode = (MethodInsnNode) node;
                    if ("java/util/Map".equals(methodInsnNode.owner)) {
                        if ("getOrDefault".equals(methodInsnNode.name) && "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;".equals(methodInsnNode.desc)) {
                            isGetOrDefault = Boolean.TRUE;
                            break;
                        } else if ("get".equals(methodInsnNode.name) && "(Ljava/lang/Object;)Ljava/lang/Object;".equals(methodInsnNode.desc)) {
                            isGetOrDefault = Boolean.FALSE;
                            break;
                        }
                    }
                }
            }
            if (node == null) {
                LOGGER.warn("Map.getOrDefault() or Map.get() invocation not found in getPattern(){}. Is Forge/Neo environment corrupted?", m.desc);
                continue;
            }
            Objects.requireNonNull(isGetOrDefault, "isGetOrDefault");

            InsnList before = new InsnList();
            {
                if (!isGetOrDefault) {  // needs to push an argument as 'default'
                    before.add(new InsnNode(Opcodes.DUP));
                    if (hasSupplierParam) { // otherwise we have no choice but to duplicate 'key'
                        maybeCreateSafeGetMethod(classNode);
                        /*
                         * fallback = String.valueOf(supplier.get()), but fail-safe
                         * invoke an external helper method, create if absent
                         */
                        before.add(new VarInsnNode(Opcodes.ALOAD, 1));
                        before.add(new MethodInsnNode(Opcodes.INVOKESTATIC, classNode.name, SAFE_GET_METHOD_NAME, SAFE_GET_METHOD_TYPE, false));
                    }
                }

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
                before.add(new MethodInsnNode(
                        Opcodes.INVOKESTATIC, "java/util/Collections",
                        "unmodifiableMap", "(Ljava/util/Map;)Ljava/util/Map;",
                        false
                ));
                // stack: [Map, String s1, String s2, String s2, String s1, UnmodifiableMap]
                before.add(new InsnNode(Opcodes.DUP2_X1));
                // stack: [Map, String s1, String s2, String s1, UnmodifiableMap, String s2, String s1, UnmodifiableMap]
                before.add(new InsnNode(Opcodes.POP2));
                // stack: [Map, String s1, String s2, String s1, UnmodifiableMap, String s2]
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
                        hasSupplierParam ? 2 : 1,
                        // params String patternName[, fallback]
                        hasSupplierParam ? new Object[]{"java/lang/String", "java/util/function/Supplier"} : new Object[]{"java/lang/String"},
                        4, new Object[]{"java/util/Map", "java/lang/String", "java/lang/String", "java/lang/Object"}
                ));
                // stack: [Map, String s1, String s2, String? null]
                before.add(new InsnNode(isGetOrDefault ? Opcodes.POP : Opcodes.POP2));
                // stack: 'get' [Map, String s1] or 'getOrDefault' [Map, String s1, String s2]
            }
            m.instructions.insertBefore(node, before);
            m.maxStack = Math.max(8, m.maxStack);
            injected = true;
        }

        if (Boolean.getBoolean("langpatch.internal.asm.dump.TransformForgeI18n")) {
            try {
                final Class<? extends ClassVisitor> c = Class.forName("org.objectweb.asm.util.CheckClassAdapter")
                        .asSubclass(ClassVisitor.class);
                ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
                ClassVisitor n = c.getConstructor(ClassVisitor.class).newInstance(cw);
                classNode.accept(n);
                byte[] bytes = cw.toByteArray();

                Path dump = Paths.get("/tmp", "ELLP_Dump", classNode.name + ".class");
                Files.createDirectories(dump.getParent());
                Files.write(dump, bytes);
            } catch (Exception e) {
                LOGGER.error("TransformForgeI18n dump failed", e);
            }
        }
        return injected;
    }

    private static final String SAFE_GET_METHOD_NAME = "b2091369-746c-4662-9246-b37efa825e52";
    private static final String SAFE_GET_METHOD_TYPE = "(Ljava/lang/String;Ljava/util/function/Supplier;)Ljava/lang/String;";

    private static void maybeCreateSafeGetMethod(ClassNode classNode) {
        if (classNode.methods.stream().noneMatch(m -> SAFE_GET_METHOD_NAME.equals(m.name) && SAFE_GET_METHOD_TYPE.equals(m.desc))) {
            MethodVisitor mv = classNode.visitMethod(
                    Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                    SAFE_GET_METHOD_NAME, SAFE_GET_METHOD_TYPE, null, null
            );
            mv.visitCode();
            /*
             * private static synthetic String <safeGet>(String fallback, Supplier<?> supplier) {
             *     return try { String.valueOf(supplier.get()) } catch (any) { fallback };
             * }
             */
            Label startLabel = new Label();
            Label catchLabel = new Label();
            mv.visitTryCatchBlock(startLabel, catchLabel, catchLabel, null);

            mv.visitLabel(startLabel);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/function/Supplier", "get", "()Ljava/lang/Object;", true);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/String", "valueOf", "(Ljava/lang/Object;)Ljava/lang/String;", false);
            mv.visitInsn(Opcodes.ARETURN);

            mv.visitLabel(catchLabel);
            mv.visitFrame(Opcodes.F_SAME1, -1, null, 1, new Object[]{"java/lang/Throwable"});
            mv.visitInsn(Opcodes.POP);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitInsn(Opcodes.ARETURN);

            mv.visitMaxs(1, 2);
            mv.visitEnd();
        }
    }
}
