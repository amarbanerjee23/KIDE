package com.kide.codegen;

import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Iec61131StGenerationTarget implements GenerationTarget {
    public static final String VERSION = "1";
    private static final Pattern FB_START = Pattern.compile("\\bFUNCTION_BLOCK\\b");
    private static final Pattern FB_END = Pattern.compile("\\bEND_FUNCTION_BLOCK\\b");

    @Override
    public String id() {
        return "iec61131-st";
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
        if (!safe.endsWith(".st")) {
            throw new GenerationException("iec61131-st target output must end with .st");
        }
        if (renderedContent.indexOf('\0') >= 0) {
            throw new GenerationException("generated Structured Text source contains a NUL byte");
        }
        int starts = countMatches(FB_START, renderedContent);
        int ends = countMatches(FB_END, renderedContent);
        if (starts == 0 || starts != ends) {
            throw new GenerationException(
                    "generated Structured Text FUNCTION_BLOCK markers are missing or unbalanced");
        }
        return new GeneratedArtifact(
                safe,
                "text/x-iec61131",
                renderedContent.getBytes(StandardCharsets.UTF_8),
                id(),
                version(),
                targetName,
                templateName);
    }

    private static int countMatches(Pattern pattern, String text) {
        int count = 0;
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            count++;
        }
        return count;
    }
}
