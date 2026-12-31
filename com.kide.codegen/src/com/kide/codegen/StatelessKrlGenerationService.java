package com.kide.codegen;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.xtext.resource.XtextResourceSet;
import org.eclipse.xtext.util.CancelIndicator;
import org.eclipse.xtext.validation.CheckMode;
import org.eclipse.xtext.validation.IResourceValidator;
import org.eclipse.xtext.validation.Issue;

import com.google.inject.Injector;
import com.kide.knowledge.KnowledgeDataset;
import com.kide.knowledge.KnowledgeProvenance;
import com.kide.krl.dsl.KrlStandaloneSetup;
import com.kide.krl.dsl.krl.KnowledgeModel;

/**
 * Stateless KRL generation service that parses, validates, and executes inline
 * {@code .krl} sources via {@link KrlGenerationService} and
 * {@link GenerationTargetRegistry#defaults()}.
 */
public final class StatelessKrlGenerationService {
    public static final int MAX_SOURCE_CHARACTERS = 5_000_000;
    private static final int MAX_ARTIFACTS = 1_000;
    private static final long MAX_TOTAL_BYTES = 5L * 1024L * 1024L;
    private static final String EMPTY_KNOWLEDGE_ETAG = GenerationHashes.sha256("kide-stateless-knowledge-v1");

    private static volatile Injector injector;

    private final GenerationTargetRegistry targets;

    public StatelessKrlGenerationService() {
        this(GenerationTargetRegistry.defaults());
    }

    public StatelessKrlGenerationService(GenerationTargetRegistry targets) {
        this.targets = Objects.requireNonNull(targets, "targets");
    }

    public GenerationOutput generate(String krlPath, String krlSource) {
        return generate(krlPath, krlSource, emptyKnowledge());
    }

    public GenerationOutput generate(
            String krlPath,
            String krlSource,
            KnowledgeDataset knowledge) {
        String safePath = requireSafeKrlPath(krlPath);
        if (krlSource == null || krlSource.isBlank()) {
            throw new IllegalArgumentException("krl source is required");
        }
        if (krlSource.length() > MAX_SOURCE_CHARACTERS) {
            throw new PayloadTooLargeException(
                    "KRL source exceeds maximum allowed length of " + MAX_SOURCE_CHARACTERS + " characters");
        }
        KnowledgeDataset dataset = knowledge == null ? emptyKnowledge() : knowledge;

        Injector runtime = injector();
        XtextResourceSet resources = runtime.getInstance(XtextResourceSet.class);
        Resource resource = resources.createResource(URI.createURI("inmemory:/" + safePath));
        try (ByteArrayInputStream input =
                new ByteArrayInputStream(krlSource.getBytes(StandardCharsets.UTF_8))) {
            resource.load(input, Map.of());
        } catch (IOException e) {
            throw new GenerationException("KRL source could not be loaded: " + e.getMessage(), e);
        }

        if (!resource.getErrors().isEmpty()) {
            Resource.Diagnostic first = resource.getErrors().get(0);
            throw new GenerationException(
                    "KRL parse/link error at line " + first.getLine() + ": " + first.getMessage());
        }

        IResourceValidator validator = runtime.getInstance(IResourceValidator.class);
        List<Issue> issues = validator.validate(resource, CheckMode.ALL, CancelIndicator.NullImpl);
        Issue error = issues.stream()
                .filter(issue -> issue.getSeverity() == org.eclipse.xtext.diagnostics.Severity.ERROR)
                .findFirst()
                .orElse(null);
        if (error != null) {
            throw new GenerationException(
                    "KRL validation failed at line " + error.getLineNumber()
                            + ": " + error.getMessage());
        }

        if (resource.getContents().size() != 1
                || !(resource.getContents().get(0) instanceof KnowledgeModel model)) {
            throw new GenerationException("KRL source must contain exactly one knowledge model");
        }

        String sourceSha = GenerationHashes.sha256(krlSource);
        GenerationContext context = new GenerationContext(
                safePath,
                "1",
                sourceSha,
                1L,
                EMPTY_KNOWLEDGE_ETAG,
                GenerationHashes.sha256("stateless|" + safePath + "|" + sourceSha),
                safePath,
                "1",
                sourceSha);

        GenerationOutput output = new KrlGenerationService(targets)
                .generate(model, dataset, context);
        enforceOutputLimits(output);
        return output;
    }

    private static String requireSafeKrlPath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new IllegalArgumentException("path is required");
        }
        String safe = GenerationPaths.requireSafeRelative(rawPath);
        if (!safe.toLowerCase(java.util.Locale.ROOT).endsWith(".krl")) {
            throw new IllegalArgumentException("generation source must be a .krl file");
        }
        return safe;
    }

    private static void enforceOutputLimits(GenerationOutput output) {
        if (output.artifacts().size() > MAX_ARTIFACTS) {
            throw new GenerationException("generated artifact count exceeds API limit");
        }
        long total = 0L;
        for (GeneratedArtifact artifact : output.artifacts()) {
            total = Math.addExact(total, artifact.bytes().length);
            if (total > MAX_TOTAL_BYTES) {
                throw new GenerationException("generated artifact bytes exceed 5 MiB API limit");
            }
        }
    }

    private static KnowledgeDataset emptyKnowledge() {
        return new KnowledgeDataset(
                KnowledgeDataset.CURRENT_SCHEMA,
                "kide-stateless",
                "PROJECT",
                "stateless",
                new KnowledgeProvenance(
                        "urn:kide:stateless:krl",
                        "KIDE",
                        "kide-stateless-codegen",
                        0L,
                        "INTERNAL"),
                List.of());
    }

    private static Injector injector() {
        Injector current = injector;
        if (current != null) return current;
        synchronized (StatelessKrlGenerationService.class) {
            current = injector;
            if (current == null) {
                current = new KrlStandaloneSetup().createInjectorAndDoEMFRegistration();
                injector = current;
            }
            return current;
        }
    }

    public static final class PayloadTooLargeException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public PayloadTooLargeException(String message) {
            super(message);
        }
    }
}
