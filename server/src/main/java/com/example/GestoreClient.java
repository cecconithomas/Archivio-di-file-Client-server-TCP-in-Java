package com.example;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class GestoreClient implements Runnable {
    private final Socket clientSocket;
    private final String cartella;

    private static final String[][] TIPI = {
        {"txt", "text/plain; charset=utf-8"},
        {"md",  "text/markdown; charset=utf-8"},
        {"csv", "text/csv; charset=utf-8"}
    };

    public GestoreClient(Socket clientSocket, String cartella) {
        this.clientSocket = clientSocket;
        this.cartella = cartella;
    }

    @Override
    public void run() {
        try (Socket socket = this.clientSocket;
             BufferedReader in = new BufferedReader(
                     new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(
                     new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)) {

            String richiesta = in.readLine();

            if (richiesta == null) {
                return;
            }

            System.out.println("Richiesta ricevuta: [" + richiesta + "]");
            elaboraRichiesta(richiesta, out);

        } catch (IOException e) {
            System.err.println("Errore di comunicazione con il client: " + e.getMessage());
        }
    }

    private void elaboraRichiesta(String richiesta, PrintWriter out) {
        String pulita = richiesta.trim();

        if (pulita.isEmpty()) {
            inviaRisposta(out, 400, "Bad Request", "text/plain; charset=utf-8", "Richiesta vuota o non valida.");
            return;
        }

        String[] parti = pulita.split("\\s+");

        if (parti.length != 3) {
            inviaRisposta(out, 400, "Bad Request", "text/plain; charset=utf-8", "La richiesta deve avere esattamente tre parti.");
            return;
        }

        String comando = parti[0];
        String risorsa = parti[1];
        String versione = parti[2];

        if (!"LEGGI".equals(comando)) {
            inviaRisposta(out, 501, "Not Implemented", "text/plain; charset=utf-8", "Comando non supportato.");
            return;
        }

        if (!risorsa.startsWith("/")) {
            inviaRisposta(out, 400, "Bad Request", "text/plain; charset=utf-8", "La risorsa deve iniziare con '/'.");
            return;
        }

        if (!versione.startsWith("ARCH/")) {
            inviaRisposta(out, 400, "Bad Request", "text/plain; charset=utf-8", "Versione non valida.");
            return;
        }

        if (!"ARCH/1.0".equals(versione)) {
            inviaRisposta(out, 505, "Version Not Supported", "text/plain; charset=utf-8", "Versione del protocollo non supportata.");
            return;
        }

        String nomeBase = risorsa.substring(1);

        if (!nomeValido(nomeBase)) {
            inviaRisposta(out, 400, "Bad Request", "text/plain; charset=utf-8", "Nome risorsa non valido.");
            return;
        }

        File fileTrovato = null;
        String contentTypeTrovato = null;

        for (String[] rigaTipo : TIPI) {
            String ext = rigaTipo[0];
            String mimeType = rigaTipo[1];

            File candidato = new File(cartella, nomeBase + "." + ext);
            if (candidato.isFile()) {
                fileTrovato = candidato;
                contentTypeTrovato = mimeType;
                break;
            }
        }

        if (fileTrovato == null) {
            String corpoErrore = "La risorsa \"" + risorsa + "\" non esiste.";
            inviaRisposta(out, 404, "Not Found", "text/plain; charset=utf-8", corpoErrore);
            return;
        }

        try {
            byte[] dati = Files.readAllBytes(fileTrovato.toPath());
            String contenuto = new String(dati, StandardCharsets.UTF_8);
            inviaRisposta(out, 200, "OK", contentTypeTrovato, contenuto);

        } catch (IOException e) {
            System.err.println("Errore durante la lettura del file " + fileTrovato.getName() + ": " + e.getMessage());
            inviaRisposta(out, 500, "Internal Server Error", "text/plain; charset=utf-8", "Errore interno del server durante la lettura del file.");
        }
    }

    private void inviaRisposta(PrintWriter out, int codice, String frase, String contentType, String corpo) {
        byte[] dati = corpo.getBytes(StandardCharsets.UTF_8);
        out.println("ARCH/1.0 " + codice + " " + frase);
        out.println("Content-Type: " + contentType);
        out.println("Content-Length: " + dati.length);
        out.println();
        out.print(corpo);
        out.flush();
    }

    private boolean nomeValido(String nome) {
        if (nome.isEmpty() || nome.contains(".") || nome.contains("/") || nome.contains("\\")) {
            return false;
        }
        return true;
    }
}