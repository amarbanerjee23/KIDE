package com.kide.codegen;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

public final class ZettaNodeGenerationTarget implements GenerationTarget {
    public static final String VERSION = "1";

    @Override
    public String id() {
        return "zetta-node";
    }

    @Override
    public String version() {
        return VERSION;
    }

    @Override
    public GeneratedArtifact generate(
            String targetName,
            String templateName,
            String outputPath,
            String renderedContent) {
        Objects.requireNonNull(renderedContent, "renderedContent");
        final String safe;
        try {
            safe = GenerationPaths.requireSafeRelative(outputPath);
        } catch (IllegalArgumentException e) {
            throw new GenerationException(e.getMessage(), e);
        }
        if (renderedContent.indexOf('\0') >= 0) {
            throw new GenerationException("generated Zetta Node.js artifact contains a NUL byte");
        }
        String mediaType;
        if (safe.endsWith(".js")) {
            mediaType = "text/javascript";
        } else if (safe.endsWith(".json")) {
            mediaType = "application/json";
        } else {
            throw new GenerationException("zetta-node target output must end with .js or .json");
        }
        return new GeneratedArtifact(
                safe,
                mediaType,
                renderedContent.getBytes(StandardCharsets.UTF_8),
                id(),
                version(),
                targetName,
                templateName);
    }
}
