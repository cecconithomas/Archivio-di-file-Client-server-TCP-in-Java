package com.example;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
             OutputStream rawOut = socket.getOutputStream()) {

            String richiesta = in.readLine();
            if (richiesta == null) {
                return;
            }

            System.out.println(richiesta);

            Map<String, String> headers = new HashMap<>();
            String riga;
            while ((riga = in.readLine()) != null) {
                if (riga.isEmpty()) {
                    break;
                }
                System.out.println(riga);
                int idx = riga.indexOf(':');
                if (idx == -1) {
                    inviaRisposta(rawOut, 400, "Bad Request", "text/plain; charset=utf-8", "Intestazione non valida.", true);
                    System.out.println("HTTP/1.0 400 Bad Request");
                    return;
                }
                String nomeHeader = riga.substring(0, idx).trim().toLowerCase();
                String valoreHeader = riga.substring(idx + 1).trim();
                headers.put(nomeHeader, valoreHeader);
            }

            if (riga == null) {
                return;
            }

            elaboraRichiesta(richiesta, headers, in, rawOut);

        } catch (IOException e) {
            System.err.println("Errore di comunicazione con il client: " + e.getMessage());
        }
    }

    private void elaboraRichiesta(String richiesta, Map<String, String> headers, BufferedReader in, OutputStream rawOut) throws IOException {
        String pulita = richiesta.trim();
        if (pulita.isEmpty()) {
            inviaRisposta(rawOut, 400, "Bad Request", "text/plain; charset=utf-8", "Richiesta vuota o non valida.", true);
            System.out.println("HTTP/1.0 400 Bad Request");
            return;
        }

        String[] parti = pulita.split("\\s+");
        if (parti.length != 3) {
            inviaRisposta(rawOut, 400, "Bad Request", "text/plain; charset=utf-8", "La richiesta deve avere esattamente tre parti.", true);
            System.out.println("HTTP/1.0 400 Bad Request");
            return;
        }

        String comando = parti[0];
        String risorsa = parti[1];
        String versione = parti[2];

        if (!"GET".equals(comando) && !"HEAD".equals(comando) && !"PUT".equals(comando)) {
            inviaRisposta(rawOut, 501, "Not Implemented", "text/plain; charset=utf-8", "Comando non supportato.", true);
            System.out.println("HTTP/1.0 501 Not Implemented");
            return;
        }

        if (!risorsa.startsWith("/")) {
            inviaRisposta(rawOut, 400, "Bad Request", "text/plain; charset=utf-8", "La risorsa deve iniziare con '/'.", true);
            System.out.println("HTTP/1.0 400 Bad Request");
            return;
        }

        if (!versione.startsWith("HTTP/")) {
            inviaRisposta(rawOut, 400, "Bad Request", "text/plain; charset=utf-8", "Versione non valida.", true);
            System.out.println("HTTP/1.0 400 Bad Request");
            return;
        }

        if (!"HTTP/1.0".equals(versione) && !"HTTP/1.1".equals(versione)) {
            inviaRisposta(rawOut, 505, "Version Not Supported", "text/plain; charset=utf-8", "Versione del protocollo non supportata.", true);
            System.out.println("HTTP/1.0 505 Version Not Supported");
            return;
        }

        if (!percorsoValido(risorsa)) {
            inviaRisposta(rawOut, 400, "Bad Request", "text/plain; charset=utf-8", "Percorso risorsa non valido.", true);
            System.out.println("HTTP/1.0 400 Bad Request");
            return;
        }

        String percorsoRelativo = risorsa.substring(1);

        if ("PUT".equals(comando)) {
            gestisciPut(percorsoRelativo, risorsa, headers, in, rawOut);
            return;
        }

        File eventualeCartella = new File(cartella, percorsoRelativo);
        if (eventualeCartella.isDirectory()) {
            inviaRisposta(rawOut, 404, "Not Found", "text/plain; charset=utf-8", "La risorsa \"" + risorsa + "\" indica una cartella.", !"HEAD".equals(comando));
            System.out.println("HTTP/1.0 404 Not Found");
            return;
        }

        String accept = headers.get("accept");
        File fileTrovato = null;
        String contentTypeTrovato = null;

        boolean usaOrdineStandard = (accept == null || accept.contains("*/*") || accept.isEmpty());

        if (usaOrdineStandard) {
            for (String[] rigaTipo : TIPI) {
                String ext = rigaTipo[0];
                String mimeType = rigaTipo[1];
                File candidato = new File(cartella, percorsoRelativo + "." + ext);
                if (candidato.isFile()) {
                    fileTrovato = candidato;
                    contentTypeTrovato = mimeType;
                    break;
                }
            }
        } else {
            String[] tipiRichiesti = accept.split(",");
            List<String[]> candidatiAccept = new ArrayList<>();
            for (String t : tipiRichiesti) {
                String mime = t.trim();
                int idxSemi = mime.indexOf(';');
                if (idxSemi != -1) {
                    mime = mime.substring(0, idxSemi).trim();
                }
                mime = mime.toLowerCase();
                for (String[] rigaTipo : TIPI) {
                    if (rigaTipo[1].startsWith(mime)) {
                        candidatiAccept.add(rigaTipo);
                    }
                }
            }

            for (String[] rigaTipo : candidatiAccept) {
                String ext = rigaTipo[0];
                String mimeType = rigaTipo[1];
                File candidato = new File(cartella, percorsoRelativo + "." + ext);
                if (candidato.isFile()) {
                    fileTrovato = candidato;
                    contentTypeTrovato = mimeType;
                    break;
                }
            }

            if (fileTrovato == null) {
                boolean esisteComunque = false;
                for (String[] rigaTipo : TIPI) {
                    File candidato = new File(cartella, percorsoRelativo + "." + rigaTipo[0]);
                    if (candidato.isFile()) {
                        esisteComunque = true;
                        break;
                    }
                }
                if (esisteComunque) {
                    inviaRisposta(rawOut, 406, "Not Acceptable", "text/plain; charset=utf-8", "Risorsa non disponibile nei formati accettati.", !"HEAD".equals(comando));
                    System.out.println("HTTP/1.0 406 Not Acceptable");
                    return;
                }
            }
        }

        if (fileTrovato == null) {
            String corpoErrore = "La risorsa \"" + risorsa + "\" non esiste.";
            inviaRisposta(rawOut, 404, "Not Found", "text/plain; charset=utf-8", corpoErrore, !"HEAD".equals(comando));
            System.out.println("HTTP/1.0 404 Not Found");
            return;
        }

        try {
            byte[] dati = Files.readAllBytes(fileTrovato.toPath());
            String contenuto = new String(dati, StandardCharsets.UTF_8);
            inviaRispostaConLunghezza(rawOut, 200, "OK", contentTypeTrovato, contenuto, dati.length, !"HEAD".equals(comando));
            System.out.println("HTTP/1.0 200 OK");

        } catch (IOException e) {
            System.err.println("Errore durante la lettura del file " + fileTrovato.getName() + ": " + e.getMessage());
            inviaRisposta(rawOut, 500, "Internal Server Error", "text/plain; charset=utf-8", "Errore interno del server durante la lettura del file.", !"HEAD".equals(comando));
            System.out.println("HTTP/1.0 500 Internal Server Error");
        }
    }

    private void gestisciPut(String percorsoRelativo, String risorsa, Map<String, String> headers, BufferedReader in, OutputStream rawOut) throws IOException {
        String contentLengthStr = headers.get("content-length");
        if (contentLengthStr == null || contentLengthStr.isEmpty()) {
            inviaRisposta(rawOut, 411, "Length Required", "text/plain; charset=utf-8", "Intestazione Content-Length mancante.", true);
            System.out.println("HTTP/1.0 411 Length Required");
            return;
        }

        int lunghezza;
        try {
            lunghezza = Integer.parseInt(contentLengthStr.trim());
            if (lunghezza < 0) {
                inviaRisposta(rawOut, 400, "Bad Request", "text/plain; charset=utf-8", "