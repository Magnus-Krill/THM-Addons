/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.mixin;

import org.junit.jupiter.api.Test;
import xyz.thm.addon.THMAddon;

import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.ClassEntry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

class MixinReferencesTest {
    private static final String MIXINS = "xyz/thm/addon/mixin/";

    /** Mixin only rejects these when the referencing code first runs, so applying every mixin does not find them. */
    @Test
    void onlyAccessorsAreReferencedFromOtherClasses() throws Exception {
        Path classes = Path.of(THMAddon.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var illegal = new TreeSet<String>();
        int mixins = 0;
        try (var files = Files.walk(classes)) {
            for (Path file : (Iterable<Path>) files.filter(path -> path.toString().endsWith(".class"))::iterator) {
                var model = ClassFile.of().parse(file);
                String owner = model.thisClass().asInternalName();
                if (owner.startsWith(MIXINS)) mixins++;
                for (var entry : model.constantPool()) {
                    if (!(entry instanceof ClassEntry reference)) continue;
                    String target = reference.asInternalName().replaceFirst("^\\[+L", "");
                    if (target.startsWith(MIXINS) && !target.startsWith(MIXINS + "accessor/")
                        && !outermost(target).equals(outermost(owner))) illegal.add(owner + " -> " + target);
                }
            }
        }
        assertTrue(mixins > 0, "No mixin classes found in " + classes);
        assertTrue(illegal.isEmpty(), "Move these types out of the mixin package:\n" + String.join("\n", illegal));
    }

    private static String outermost(String name) {
        return name.replaceFirst("[$;].*", "");
    }
}
