package com.kide.codegen;

import java.nio.charset.StandardCharsets;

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
        final String safe;
        try {
            safe = GenerationPaths.requireSafeRelative(outputPath);
        } catch (IllegalArgumentException e) {
            throw new GenerationException(e.getMessage(), e);
        }
        if (renderedContent.indexOf('\0') >= 0) {
            throw new GenerationException("generated ROS 2 artifact contains a NUL byte");
        }
        final String mediaType;
        if (safe.endsWith(".py")) {
            mediaType = "text/x-python";
        } else if (safe.endsWith(".xml")) {
            mediaType = "application/xml";
        } else if (safe.endsWith(".cfg") || safe.contains("/resource/")) {
            mediaType = "text/plain";
        } else {
            throw new GenerationException(
                    "ros2-python target output must be a .py, .xml, .cfg, or resource marker file");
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
