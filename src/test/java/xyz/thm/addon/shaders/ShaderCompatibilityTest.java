/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.shaders;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Compiler and linker checks without a game or GPU context. */
class ShaderCompatibilityTest {
    @TempDir
    Path temporary;

    private record Program(String name, String vertex, String fragment) {}
    private record Result(int exitCode, String log, byte[] spirv) {}

    @BeforeAll
    static void requireCompiler() throws Exception {
        try {
            Process process = new ProcessBuilder("glslangValidator", "--version")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            try {
                assertTrue(process.waitFor(10, TimeUnit.SECONDS), "glslangValidator timed out");
                assertEquals(0, process.exitValue(), "glslangValidator is unavailable");
            } finally {
                process.destroyForcibly();
            }
        } catch (IOException e) {
            String message = "Install glslangValidator and put it on PATH (Arch: glslang; Ubuntu: glslang-tools).";
            if (Boolean.getBoolean("thm.requireShaderCompiler")) fail(message, e);
            assumeTrue(false, "Shader checks skipped: " + message);
        }
    }

    @TestFactory
    Stream<DynamicTest> programsCompileAndLink() throws Exception {
        List<Program> programs = programs();
        return programs.stream().map(program -> DynamicTest.dynamicTest(program.name, () -> {
            Result result = compile(program);
            assertEquals(0, result.exitCode, result.log);
            if (!program.name.startsWith("post/")) assertNoTextureResources(result.spirv);
        }));
    }

    @Test
    void rejectsUnboundSamplerEvenWhenUnused() throws Exception {
        Result result = compile(new Program("unused-sampler",
            resource("/assets/minecraft/shaders/core/screenquad.vsh"), """
                #version 330 core
                uniform sampler2D Unbound;
                layout(location = 0) out vec4 fragColor;
                void main() { fragColor = vec4(1.0); }
                """));
        assertEquals(0, result.exitCode, result.log);
        assertThrows(AssertionError.class, () -> assertNoTextureResources(result.spirv));
    }

    private static void assertNoTextureResources(byte[] spirv) {
        ByteBuffer words = ByteBuffer.wrap(spirv).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(0x07230203, words.getInt(), "Invalid SPIR-V magic");
        words.position(20);
        while (words.hasRemaining()) {
            int instruction = words.getInt();
            int size = instruction >>> 16;
            assertTrue(size > 0 && (size - 1) * 4 <= words.remaining(), "Invalid SPIR-V instruction");
            int next = words.position() + (size - 1) * 4;
            // OpVariable's UniformConstant storage includes samplers and images, even unused ones.
            if ((instruction & 0xffff) == 59) {
                assertTrue(size >= 4, "Invalid OpVariable");
                words.getInt();
                words.getInt();
                assertNotEquals(0, words.getInt(), "Background pipeline does not bind samplers or images");
            }
            words.position(next);
        }
    }

    @TestFactory
    Stream<DynamicTest> compilerRejectsBrokenPrograms() throws Exception {
        String vertex = resource("/assets/minecraft/shaders/core/screenquad.vsh");
        List<Program> broken = List.of(
            new Program("invalid-syntax", vertex, "#version 330 core\nvoid main() { invalid GLSL; }"),
            new Program("varying-type-mismatch", vertex, """
                #version 330 core
                #extension GL_ARB_separate_shader_objects : require
                layout(location = 0) in vec3 texCoord;
                layout(location = 0) out vec4 fragColor;
                void main() { fragColor = vec4(texCoord, 1.0); }
                """),
            new Program("missing-location", vertex, """
                #version 330 core
                in vec2 texCoord;
                layout(location = 0) out vec4 fragColor;
                void main() { fragColor = vec4(texCoord, 0.0, 1.0); }
                """)
        );
        return broken.stream().map(program -> DynamicTest.dynamicTest(program.name, () -> {
            Result result = compile(program);
            assertNotEquals(0, result.exitCode, "Broken shader passed: " + result.log);
            assertTrue(result.log.contains("ERROR"), result.log);
        }));
    }

    private List<Program> programs() throws IOException {
        List<Program> programs = new ArrayList<>();
        String screenquad = resource("/assets/minecraft/shaders/core/screenquad.vsh");
        for (String folder : List.of("", "post/")) {
            int before = programs.size();
            try (var files = Files.list(Path.of("src/main/resources/assets/thm-addon/shaders/" + folder))) {
                for (Path file : files.filter(p -> p.toString().endsWith(".fsh")).sorted().toList()) {
                    String name = folder + file.getFileName();
                    programs.add(new Program(name, screenquad, resource("/assets/thm-addon/shaders/" + name)));
                }
            }
            assertTrue(programs.size() > before, "No shaders discovered in shaders/" + folder);
        }
        programs.add(new Program("world/lines", resource("/assets/thm-addon/shaders/world/lines.vsh"),
            resource("/assets/thm-addon/shaders/world/lines.fsh")));
        return programs;
    }

    /** Both backends start from this SPIR-V, so locations must be explicit; Minecraft only assigns bindings. */
    private Result compile(Program program) throws Exception {
        Path directory = Files.createTempDirectory(temporary, "shader-");
        Path vertex = directory.resolve("program.vert");
        Path fragment = directory.resolve("program.frag");
        Files.writeString(vertex, program.vertex);
        Files.writeString(fragment, program.fragment);
        Path log = directory.resolve("compiler.log");
        Process process = new ProcessBuilder("glslangValidator", "-l", "-V", "--target-env", "vulkan1.2",
            "--auto-map-bindings", "-o", directory.resolve("program.spv").toString(), vertex.toString(), fragment.toString())
            .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "Shader compiler timed out: " + program.name);
            byte[] spirv = process.exitValue() == 0 ? Files.readAllBytes(directory.resolve("program.spv")) : null;
            return new Result(process.exitValue(), Files.readString(log), spirv);
        } finally {
            process.destroyForcibly();
        }
    }

    private static String resource(String name) throws IOException {
        try (InputStream in = ShaderCompatibilityTest.class.getResourceAsStream(name)) {
            assertNotNull(in, "Missing shader resource: " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
