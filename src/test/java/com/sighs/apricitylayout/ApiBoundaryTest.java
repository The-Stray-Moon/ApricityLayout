package com.sighs.apricitylayout;

import com.sighs.apricitylayout.api.NodeId;

import com.sighs.apricitylayout.api.LayoutTree;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiBoundaryTest {
    private static final String API = LayoutTree.class.getPackage().getName();
    private static final Pattern INTERNAL = Pattern.compile("com\\.sighs\\.apricitylayout\\.(?!api(?:\\.|$))");

    @Test
    void rootPackageContainsOnlyTheTwoEntryTypes() throws Exception {
        Path root = Paths.get(LayoutTree.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                .resolve(API.replace('.', '/'));
        try (Stream<Path> entries = Files.list(root)) {
            List<String> names = entries
                    .filter(path -> path.toString().endsWith(".class"))
                    .map(path -> path.getFileName().toString())
                    .filter(name -> !name.contains("$"))
                    .sorted()
                    .collect(Collectors.toList());
            assertEquals(Arrays.asList("LayoutTree.class", "NodeId.class"), names);
        }
    }

    @Test
    void publicSignaturesOnlyExposeApiAndJdkTypes() throws Exception {
        Path classes = Paths.get(LayoutTree.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        try (Stream<Path> entries = Files.walk(classes.resolve(API.replace('.', '/')))) {
            for (Path path : (Iterable<Path>) entries::iterator) {
                String relative = classes.relativize(path).toString().replace(path.getFileSystem().getSeparator(), ".");
                if (!relative.endsWith(".class")) continue;
                String name = relative.substring(0, relative.length() - 6);
                Class<?> type = Class.forName(name, false, LayoutTree.class.getClassLoader());
                if (type.isSynthetic() || type.isAnonymousClass()) continue;
                if (type.getEnclosingClass() == null) {
                    assertTrue(Modifier.isPublic(type.getModifiers()), "Internal implementation in api: " + type);
                    assertFalse(type.getSimpleName().endsWith("Cache"), name);
                }
                if (!exposed(type.getModifiers())) continue;
                check(type.toGenericString());
                if (type.getGenericSuperclass() != null) check(type.getGenericSuperclass().getTypeName());
                for (java.lang.reflect.Type contract : type.getGenericInterfaces()) check(contract.getTypeName());
                for (java.lang.reflect.Method method : type.getDeclaredMethods())
                    if (exposed(method.getModifiers())) check(method.toGenericString());
                for (java.lang.reflect.Constructor<?> constructor : type.getDeclaredConstructors())
                    if (exposed(constructor.getModifiers())) check(constructor.toGenericString());
                for (java.lang.reflect.Field field : type.getDeclaredFields())
                    if (exposed(field.getModifiers())) check(field.toGenericString());
            }
        }
    }

    private static boolean exposed(int modifiers) {
        return Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers);
    }

    private static void check(String signature) {
        assertFalse(INTERNAL.matcher(signature).find(), signature);
    }
}
