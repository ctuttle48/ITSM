import java.io.BufferedReader;
import java.net.URI;
import java.net.http.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

// Run from the repository root with: java tests/PreviewTest.java
public class PreviewTest {
    private static final HttpClient CLIENT = HttpClient.newHttpClient();
    private static URI base;
    private static final String REQUEST = "service=issue&priority=Normal&subject=Test+screen&description=A%26B%0A%22example%22";

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("itsm-preview-test-");
        try {
            run(dir, false);
            run(dir, true);
            System.out.println("Preview checks passed, including persistence after restart.");
        } finally {
            for (String name : new String[]{"IT-1001.properties", "IT-1001.tmp", "port", "preview.lock"})
                Files.deleteIfExists(dir.resolve(name));
            Files.deleteIfExists(dir);
        }
    }

    private static void run(Path dir, boolean restarted) throws Exception {
        Process server = new ProcessBuilder(
            ProcessHandle.current().info().command().orElseThrow(),
            "-Dport=0", "-Ddemo.dir=" + dir, "backend/ServiceCenter.java"
        ).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (BufferedReader output = server.inputReader()) {
            String url = output.lines().filter(line -> line.startsWith("Local preview: ")).findFirst().orElseThrow();
            base = URI.create(url.substring("Local preview: ".length()));
            if (restarted) {
                check("api/tickets", null, 200, "\"status\":\"Resolved\"");
                check("api/tickets/IT-1001/status", "status=Open", 200, "\"status\":\"Open\"");
                return;
            }
            check("", null, 200, "IT Service Center");
            for (String asset : new String[]{"app.js", "tickets.js", "style.css", "emprise.svg", "support.svg",
                    "react.production.min.js", "react-dom.production.min.js"}) {
                check(asset, null, 200, Files.readString(Path.of("frontend", asset)));
            }
            check("api/tickets", null, 200, "[]");
            check("api/tickets", REQUEST.replace("Test+screen", "+"), 400, "error");
            check("api/tickets", REQUEST.replace("Normal", "Unknown"), 400, "error");
            check("api/tickets", REQUEST, 201, "\"id\":\"IT-1001\"");
            check("api/tickets", null, 200, "A&B\\n\\\"example\\\"");
            check("api/tickets/IT-1001/status", "status=Resolved", 409, "error");
            check("api/tickets/IT-1001/status", "status=In+progress", 200, "\"status\":\"In progress\"");
            check("api/tickets/IT-1001/status", "status=Resolved", 200, "\"status\":\"Resolved\"");
            check("api/tickets/IT-9999/status", "status=Open", 404, "error");
        } finally {
            server.destroyForcibly().waitFor();
        }
    }

    private static void check(String path, String body, int status, String expected) throws Exception {
        var request = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(5));
        if (body != null) {
            request.header("X-ITSM-Demo", "1").header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        }
        var result = CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
        if (result.statusCode() != status || !result.body().contains(expected))
            throw new AssertionError(path + " returned " + result.statusCode() + " with unexpected content");
    }
}
