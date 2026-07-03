package com.owlstudy;

import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;
import org.semanticweb.owlapi.search.EntitySearcher;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Loads an OWL file and writes two JSONL files:
 *  - iris.jsonl     : every line {"value":"<IRI string>"}
 *  - literals.jsonl : every line {"value":"<literal string>"}
 *
 * All paths are hard-coded for your machine.
 */
public class Extract {

    // ---- HARDCODED PATHS (your request) ----
    private static final Path OWL_FILE         = Paths.get("C:\\Users\\emad\\Documents\\owl_compression\\data\\original\\00007.owl_functional.owl");
    private static final Path IRIS_JSONL       = Paths.get("C:\\Users\\emad\\Documents\\owl_compression\\results\\iris.jsonl");
    private static final Path LITERALS_JSONL   = Paths.get("C:\\Users\\emad\\Documents\\owl_compression\\results\\literals.jsonl");

    public static void main(String[] args) {
        try {
            Files.createDirectories(IRIS_JSONL.getParent());
            System.out.println("[Extract] Loading: " + OWL_FILE);

            OWLOntologyManager man = OWLManager.createOWLOntologyManager();
            OWLOntology ont = man.loadOntologyFromOntologyDocument(OWL_FILE.toFile());

            // ---- Collect IRIs (entities in signature + annotation subjects/values that are IRIs)
            Set<String> iriStrings = new LinkedHashSet<>();

            // Entities in signature
            ont.signature().forEach(ent -> iriStrings.add(ent.getIRI().toString()));

            // Annotation assertion subjects that are IRIs
            ont.axioms(AxiomType.ANNOTATION_ASSERTION).forEach(ax -> {
                OWLAnnotationSubject subj = ax.getSubject();
                if (subj instanceof IRI iri) iriStrings.add(iri.toString());
                if (ax.getValue() instanceof IRI valIri) iriStrings.add(valIri.toString());
            });

            // Data/Object property assertion individuals IRIs
            ont.axioms(AxiomType.OBJECT_PROPERTY_ASSERTION).forEach(ax -> {
                iriStrings.add(asIri(ax.getSubject()));
                iriStrings.add(asIri(ax.getObject()));
            });
            ont.axioms(AxiomType.DATA_PROPERTY_ASSERTION).forEach(ax -> {
                iriStrings.add(asIri(ax.getSubject()));
            });

            // ---- Collect Literals (annotation values + data property assertions)
            Set<String> literalStrings = new LinkedHashSet<>();

            // Annotation values that are literals
            ont.axioms(AxiomType.ANNOTATION_ASSERTION).forEach(ax -> {
                if (ax.getValue().asLiteral().isPresent()) {
                    OWLLiteral lit = ax.getValue().asLiteral().get();
                    literalStrings.add(lit.getLiteral());
                }
            });

            // Data property assertion values
            ont.axioms(AxiomType.DATA_PROPERTY_ASSERTION).forEach(ax -> {
                OWLLiteral lit = ax.getObject();
                literalStrings.add(lit.getLiteral());
            });

            // Also scan annotations on entities (EntitySearcher helper)
            for (OWLEntity e : ont.getSignature()) {
                EntitySearcher.getAnnotations(e, ont).forEach(ann -> {
                    ann.getValue().asLiteral().ifPresent(l -> literalStrings.add(l.getLiteral()));
                    if (ann.getValue() instanceof IRI iri) iriStrings.add(iri.toString());
                });
            }

            // ---- Write JSONL files
            writeJsonl(IRIS_JSONL, iriStrings);
            writeJsonl(LITERALS_JSONL, literalStrings);

            System.out.println("[Extract] Wrote:");
            System.out.println("  " + IRIS_JSONL + "  (" + iriStrings.size() + " lines)");
            System.out.println("  " + LITERALS_JSONL + "  (" + literalStrings.size() + " lines)");
        } catch (OWLOntologyCreationException e) {
            System.err.println("[Extract] Failed to load ontology: " + e.getMessage());
            System.exit(2);
        } catch (IOException e) {
            System.err.println("[Extract] IO error: " + e.getMessage());
            System.exit(3);
        }
    }

    // ===== helpers =====

    private static String asIri(OWLIndividual ind) {
        if (ind.isNamed()) return ind.asOWLNamedIndividual().getIRI().toString();
        return "_:anon"; // blank node marker; still useful as a string
    }

    private static void writeJsonl(Path path, Collection<String> values) throws IOException {
        // Sort for deterministic output (optional)
        List<String> list = values.stream().filter(Objects::nonNull).collect(Collectors.toList());

        try (BufferedWriter w = Files.newBufferedWriter(path, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
            for (String v : list) {
                // minimal JSON object per line
                String json = "{\"value\":\"" + escapeJson(v) + "\"}";
                w.write(json);
                w.newLine();
            }
        }
    }

    private static String escapeJson(String s) {
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\b' -> b.append("\\b");
                case '\f' -> b.append("\\f");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        return b.toString();
    }
}
