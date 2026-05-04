package com.bolt.workbench.backend.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class RepositoryBoundaryArchitectureTest {

    @Test
    void applicationLayerShouldNotDependOnMapper() throws IOException {
        // 以源码扫描的方式守住 C-MBF-02：application 层不能直接依赖 Mapper。
        List<Path> applicationFiles;
        try (Stream<Path> stream = Files.walk(Path.of("src/main/java/com/bolt/workbench/backend/modules"))) {
            applicationFiles = stream
                    .filter(path -> path.toString().contains("\\application\\"))
                    .filter(path -> path.toString().endsWith(".java"))
                    .toList();
        }
        for (Path file : applicationFiles) {
            String code = Files.readString(file);
            assertFalse(code.contains(".infrastructure.persistence.mapper."),
                    () -> "application layer should not import mapper directly: " + file);
        }
    }
}

