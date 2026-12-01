package com.warehousesale.pos;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.extension.AnnotatedElementContext;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.io.TempDirFactory;

/** Keeps local SQLite fixtures inside the writable workspace during sandboxed runs. */
public final class PayNowTestTempDirFactory implements TempDirFactory {
    @Override
    public Path createTempDirectory(AnnotatedElementContext element, ExtensionContext context)
            throws Exception {
        Path root = Path.of("build", "test-tmp");
        Files.createDirectories(root);
        return Files.createTempDirectory(root, "paynow-");
    }
}
