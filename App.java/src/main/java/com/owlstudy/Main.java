package com.owlstudy;

public class Main {

    public static void main(String[] args) {
        System.out.println("=================================");
        System.out.println("OWL Ontology Compression Project");
        System.out.println("=================================");

        System.out.println();
        System.out.println("[Main] Starting ontology extraction...");
        Extract.main(new String[0]);

        System.out.println();
        System.out.println("[Main] Starting compression benchmark...");
        Compress.main(new String[0]);

        System.out.println();
        System.out.println("[Main] Project execution completed.");
    }
}