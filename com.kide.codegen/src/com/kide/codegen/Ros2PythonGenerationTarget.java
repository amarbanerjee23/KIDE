package com.kide.codegen;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

public final class Ros2PythonGenerationTarget implements GenerationTarget {
    public static final String VERSION = "1";

    @Override
    public String id() {
        return "ros2-python";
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
            throw new GenerationException("generated ROS 2 artifact contains a NUL byte");
        }
        String mediaType = mediaTypeFor(safe);
        return new GeneratedArtifact(
                safe,
                mediaType,
                renderedContent.getBytes(StandardCharsets.UTF_8),
                id(),
                version(),
                targetName,
                templateName);
    }

    private static String mediaTypeFor(String safePath) {
        if (safePath.endsWith(".py")) {
            return "text/x-python";
        }
        if (safePath.endsWith(".xml")) {
            return "application/xml";
        }
        if (safePath.endsWith(".cfg") || safePath.contains("/resource/")) {
            return "text/plain";
        }
        throw new GenerationException(
                "ros2-python target output must be a .py, .xml, .cfg, or resource marker path");
    }
}
