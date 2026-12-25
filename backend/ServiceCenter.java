import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.awt.Desktop;
import java.io.IOException;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.*;
import static java.nio.file.StandardOpenOption.*;

public class ServiceCenter {
    private static final Path DATA = Path.of(System.getProperty("demo.dir", ".itsm-demo"));
    private static final Map<String, String> ASSETS = Map.of(
        "/index.html", "text/html", "/style.css", "text/css", "/emprise.svg", "image/svg+xml",
        "/react.production.min.js", "text/javascript", "/react-dom.production.min.js", "text/javascript",
        "/tickets.js", "text/javascript", "/app.js", "text/javascript", "/support.svg", "image/svg+xml"
    );
    private static final Map<String, String> NEXT = Map.of(
        "Open", "In progress", "In progress", "Resolved", "Resolved", "Open"
    );
    private final Map<String, Properties> tickets = new LinkedHashMap<>();
    private int nextId = 1001;

    public static void main(String[] args) throws Exception {
        boolean open = args.length > 0 && args[0].equals("--open");
        Files.createDirectories(DATA);
        // A second double-click reopens this checkout instead of creating a second writer.
        try (var channel = FileChannel.open(DATA.resolve("preview.lock"), CREATE, WRITE);
             var lock = channel.tryLock()) {
            Path portFile = DATA.resolve("port");
            if (lock == null) {
                show(Integer.parseInt(Files.readString(portFile)), open);
                return;
            }
            var app = new ServiceCenter();
            app.loadTickets();
            HttpServer server;
            try {
                server = listen(Integer.getInteger("port", 8080));
            } catch (BindException busy) {
                server = listen(0);
            }
            server.createContext("/", app::handle);
            server.start();
            int port = server.getAddress().getPort();
            Files.writeString(portFile, Integer.toString(port));
            System.out.println("Leave this window open while reviewing. Press Ctrl+C to stop.");
            show(port, open);
            new CountDownLatch(1).await();
        }
    }

    private static HttpServer listen(int port) throws IOException {
        return HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
    }

    private static void show(int port, boolean open) {
        URI url = URI.create("http://127.0.0.1:" + port + "/");
        System.out.println("Local preview: " + url);
        if (open) {
            try {
                Desktop.getDesktop().browse(url);
            } catch (IOException | UnsupportedOperationException e) {
                System.out.println("Open the link above in your browser.");
            }
        }
    }

    private void handle(HttpExchange request) throws IOException {
        try (request) {
            request.getResponseHeaders().set("Cache-Control", "no-store");
            request.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            String host = request.getRequestHeaders().getFirst("Host");
            int port = request.getLocalAddress().getPort();
            if (!("127.0.0.1:" + port).equals(host) && !("localhost:" + port).equals(host)) {
                request.sendResponseHeaders(403, -1);
                return;
            }
            String path = request.getRequestURI().getPath();
            if (path.equals("/")) path = "/index.html";
            if (path.startsWith("/api/")) {
                try {
                    api(request, path);
                } catch (IllegalArgumentException invalid) {
                    error(request, 400, "Check the ticket fields and try again.");
                } catch (IOException failure) {
                    if (request.getResponseCode() != -1) throw failure;
                    error(request, 500, "Unable to save the ticket on this computer.");
                }
            } else if (request.getRequestMethod().equals("GET") && ASSETS.containsKey(path)) {
                send(request, 200, ASSETS.get(path), Files.readAllBytes(Path.of("frontend", path.substring(1))));
            } else {
                request.sendResponseHeaders(404, -1);
            }
        }
    }

    private synchronized void api(HttpExchange request, String path) throws IOException {
        String method = request.getRequestMethod();
        boolean collection = path.equals("/api/tickets");
        if (method.equals("GET") && collection) {
            String list = tickets.values().stream().map(ServiceCenter::json).collect(Collectors.joining(",", "[", "]"));
            send(request, 200, "application/json", list.getBytes(UTF_8));
            return;
        }
        if (!method.equals("POST") || (!collection && !path.matches("/api/tickets/IT-[0-9]+/status"))) {
            error(request, 404, "Unknown ticket endpoint.");
            return;
        }
        var headers = request.getRequestHeaders();
        String origin = headers.getFirst("Origin");
        // Only the local app can write. Do not enable cross-origin requests.
        if (!"1".equals(headers.getFirst("X-ITSM-Demo")) ||
            (origin != null && !origin.equals("http://" + headers.getFirst("Host")))) {
            error(request, 403, "Use the local preview to change tickets.");
            return;
        }
        var fields = parseForm(request);
        var ticket = new Properties();
        String now = Instant.now().toString();
        if (collection) {
            ticket.setProperty("id", "IT-" + nextId);
            ticket.setProperty("service", choice(fields, "service", Set.of("issue", "access", "device")));
            ticket.setProperty("priority", choice(fields, "priority", Set.of("Low", "Normal", "High")));
            String subject = fields.getProperty("subject", "").strip();
            String description = fields.getProperty("description", "").strip();
            if (subject.isEmpty() || subject.length() > 100 || description.length() > 1000)
                throw new IllegalArgumentException();
            ticket.setProperty("subject", subject);
            ticket.setProperty("description", description);
            ticket.setProperty("status", "Open");
            ticket.setProperty("created", now);
        } else {
            Properties current = tickets.get(path.split("/")[3]);
            if (current == null) {
                error(request, 404, "Ticket not found.");
                return;
            }
            String status = fields.getProperty("status");
            if (!NEXT.get(current.getProperty("status")).equals(status)) {
                error(request, 409, "This ticket changed. Refresh to see its current status.");
                return;
            }
            ticket.putAll(current);
            ticket.setProperty("status", status);
        }
        ticket.setProperty("updated", now);
        save(ticket);
        if (collection) nextId++;
        send(request, collection ? 201 : 200, "application/json", json(ticket).getBytes(UTF_8));
    }

    private static Properties parseForm(HttpExchange request) throws IOException {
        byte[] bytes = request.getRequestBody().readNBytes(16385);
        if (bytes.length > 16384) throw new IllegalArgumentException();
        var fields = new Properties();
        for (String pair : new String(bytes, UTF_8).split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length != 2) throw new IllegalArgumentException();
            String value = URLDecoder.decode(parts[1], UTF_8);
            if (value.matches("(?s).*[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F].*")) throw new IllegalArgumentException();
            fields.setProperty(parts[0], value);
        }
        return fields;
    }

    private static String choice(Properties fields, String key, Set<String> allowed) {
        String value = fields.getProperty(key, "");
        if (!allowed.contains(value)) throw new IllegalArgumentException();
        return value;
    }

    private void loadTickets() throws IOException {
        try (var files = Files.newDirectoryStream(DATA, "IT-*.properties")) {
            for (Path file : files) {
                var ticket = new Properties();
                try (var reader = Files.newBufferedReader(file)) {
                    ticket.load(reader);
                }
                String id = ticket.getProperty("id");
                if (!file.getFileName().toString().equals(id + ".properties") || !id.matches("IT-[0-9]+"))
                    throw new IOException("Invalid demo ticket file: " + file);
                tickets.put(id, ticket);
                nextId = Math.max(nextId, Integer.parseInt(id.substring(3)) + 1);
            }
        }
    }

    private void save(Properties ticket) throws IOException {
        String id = ticket.getProperty("id");
        Path temp = DATA.resolve(id + ".tmp");
        try (var writer = Files.newBufferedWriter(temp)) {
            ticket.store(writer, "IT Service Center demo");
        }
        Files.move(temp, DATA.resolve(id + ".properties"), ATOMIC_MOVE, REPLACE_EXISTING);
        tickets.put(id, ticket);
    }

    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r")
            .replace("\n", "\\n").replace("\t", "\\t") + "\"";
    }

    private static String json(Properties fields) {
        return fields.stringPropertyNames().stream().map(key -> quote(key) + ":" + quote(fields.getProperty(key)))
            .collect(Collectors.joining(",", "{", "}"));
    }

    private static void error(HttpExchange request, int status, String message) throws IOException {
        send(request, status, "application/json", ("{\"error\":" + quote(message) + "}").getBytes(UTF_8));
    }

    private static void send(HttpExchange request, int status, String type, byte[] body) throws IOException {
        request.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
        request.sendResponseHeaders(status, body.length);
        request.getResponseBody().write(body);
    }
}
