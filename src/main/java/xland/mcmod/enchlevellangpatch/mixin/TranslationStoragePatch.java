package xland.mcmod.enchlevellangpatch.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.slf4j.LoggerFactory;
import xland.mcmod.enchlevellangpatch.mixin.ext.AsmExtension;
import xland.mcmod.enchlevellangpatch.mixin.ext.BypassNonReplaceablePrefixes;
import xland.mcmod.enchlevellangpatch.mixin.ext.PutFieldGuardCheck;

import java.lang.reflect.Modifier;

record TranslationStoragePatch(String thisClassName,
                               boolean putFieldGuardCheck,
                               boolean bypassNonReplaceablePrefixes) implements AsmExtension<ClassNode> {

    @Override
    public boolean applyPatch(ClassNode target) {
        var methodNode = target.methods.stream()
                .filter(m -> !Modifier.isStatic(m.access) && "getOrDefault".equals(m.name) &&
                        "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;".equals(m.desc))
                .findAny();
        if (methodNode.isEmpty()) {
            LoggerFactory.getLogger(TranslationStoragePatch.class).error(
                    "Target method not found: non-static String getOrDefault(String, String)"
            );
            return false;
        }

        String fieldName = PutFieldGuardCheck.sourceFieldName;
        if (putFieldGuardCheck) {
            if (new PutFieldGuardCheck(thisClassName).applyPatch(target)) {
                fieldName = PutFieldGuardCheck.viewFieldName;
            }
        }

        new AsmTranslationStorage(thisClassName, fieldName, putFieldGuardCheck)
                .applyPatch(methodNode.get());

        if (bypassNonReplaceablePrefixes) {
            return new BypassNonReplaceablePrefixes().applyPatch(target);
        } else {
            return true;
        }
    }
}
