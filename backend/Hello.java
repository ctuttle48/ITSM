import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

public class Hello {
    public static void main(String[] args) throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", Integer.getInteger("port", 8080)), 0);
        var assets = Set.of("/emprise.svg", "/index.html", "/app.js", "/style.css",
                "/react.production.min.js", "/react-dom.production.min.js");
        server.createContext("/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                if (path.equals("/")) path = "/index.html";
                byte[] body;
                String type;
                if (path.equals("/api/hello")) {
                    type = "application/json";
                    body = "{\"message\":\"Hello, World!\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                } else if (assets.contains(path)) {
                    type = path.endsWith(".svg") ? "image/svg+xml" : path.endsWith(".js") ? "text/javascript" :
                            path.endsWith(".css") ? "text/css" : "text/html";
                    body = Files.readAllBytes(Path.of("frontend", path.substring(1)));
                } else {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                exchange.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        System.out.println("Open http://127.0.0.1:" + server.getAddress().getPort());
    }
}

