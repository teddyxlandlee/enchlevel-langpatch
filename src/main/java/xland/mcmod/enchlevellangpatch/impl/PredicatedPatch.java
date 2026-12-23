package xland.mcmod.enchlevellangpatch.impl;

import xland.mcmod.enchlevellangpatch.api.EnchantmentLevelLangPatch;

import java.util.Objects;
import java.util.function.Predicate;

record PredicatedPatch(Predicate<String> keyPredicate, EnchantmentLevelLangPatch langPatch) {
    PredicatedPatch {
        Objects.requireNonNull(keyPredicate, "keyPredicate");
        Objects.requireNonNull(langPatch, "langPatch");
    }
}
