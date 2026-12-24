package com.gtour.debugkit;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Serveur HTTP minimal (une requête à la fois) pour l'API de debug. Écoute uniquement sur la boucle
 * locale : le PC l'atteint par {@code adb forward}.
 */
public final class MiniHttp implements Closeable {

  public interface Handler {
    Response handle(String method, String path, String body) throws Exception;
  }

  public record Response(int status, String contentType, byte[] body) {

    public static Response json(int status, String json) {
      return new Response(status, "application/json; charset=utf-8", utf8(json));
    }

    public static Response png(byte[] bytes) {
      return new Response(200, "image/png", bytes);
    }
  }

  private final ServerSocket server;
  private final Handler handler;

  /** {@code port} 0 : port libre choisi par le système (voir {@link #port()}). */
  public MiniHttp(int port, Handler handler) throws IOException {
    this.server = new ServerSocket(port, 4, InetAddress.getLoopbackAddress());
    this.handler = handler;
  }

  public int port() {
    return server.getLocalPort();
  }

  public void start() {
    Thread t = new Thread(this::loop, "debug-http");
    t.setDaemon(true);
    t.start();
  }

  private void loop() {
    while (!server.isClosed()) {
      try (Socket s = server.accept()) {
        s.setSoTimeout(5000);
        serve(s);
      } catch (IOException | RuntimeException e) {
        // une requête mal formée ne doit pas tuer le thread : on passe à la suivante
        if (server.isClosed()) {
          return;
        }
      }
    }
  }

  private void serve(Socket s) throws IOException {
    InputStream in = new BufferedInputStream(s.getInputStream());
    String requestLine = readLine(in);
    if (requestLine == null) {
      return;
    }
    String[] parts = requestLine.split(" ");
    int length = 0;
    boolean badLength = false;
    String header;
    while ((header = readLine(in)) != null && !header.isEmpty()) {
      if (header.regionMatches(true, 0, "content-length:", 0, 15)) {
        try {
          length = Integer.parseInt(header.substring(15).trim());
          badLength |= length < 0;
        } catch (NumberFormatException e) {
          badLength = true;
        }
      }
    }
    Response r;
    if (badLength) {
      r = Response.json(400, "{\"error\":\"Content-Length invalide\"}");
    } else {
      byte[] raw = new byte[length]; // pas de readNBytes : API 33, minSdk 26
      new java.io.DataInputStream(in).readFully(raw);
      String body = new String(raw, StandardCharsets.UTF_8);
      try {
        r = handler.handle(parts[0], parts.length > 1 ? parts[1] : "/", body);
      } catch (Exception e) {
        r = Response.json(500, "{\"error\":" + quote(String.valueOf(e)) + "}");
      }
    }
    String head =
        "HTTP/1.1 "
            + r.status()
            + " X\r\nContent-Type: "
            + r.contentType()
            + "\r\nContent-Length: "
            + r.body().length
            + "\r\nConnection: close\r\n\r\n";
    OutputStream out = s.getOutputStream();
    out.write(head.getBytes(StandardCharsets.US_ASCII));
    out.write(r.body());
    out.flush();
  }

  private static String readLine(InputStream in) throws IOException {
    ByteArrayOutputStream line = new ByteArrayOutputStream();
    int c;
    while ((c = in.read()) != -1) {
      if (c == '\n') {
        return ascii(line).replace("\r", "");
      }
      line.write(c);
    }
    return line.size() == 0 ? null : ascii(line);
  }

  private static String ascii(ByteArrayOutputStream line) {
    return new String(line.toByteArray(), StandardCharsets.US_ASCII); // toString(Charset) : API 33
  }

  private static byte[] utf8(String s) {
    return s.getBytes(StandardCharsets.UTF_8);
  }

  static String quote(String s) {
    return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
  }

  @Override
  public void close() throws IOException {
    server.close();
  }
}
