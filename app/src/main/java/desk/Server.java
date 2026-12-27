package desk;

import static desk.Db.*;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.*;

public class Server {
  static final Map<String, AtomicInteger> limits = new ConcurrentHashMap<>();
  static final Semaphore pool = new Semaphore(24);
  static final Set<String> shared =
      Set.of(
          "emprise.svg",
          "support.svg",
          "style.css",
          "react.production.min.js",
          "react-dom.production.min.js");

  static void send(HttpExchange req, int code, String type, byte[] bytes) throws IOException {
    req.getResponseHeaders().set("Content-Type", type);
    req.sendResponseHeaders(code, bytes.length);
    req.getResponseBody().write(bytes);
  }

  static void json(HttpExchange req, int code, Object value) throws IOException {
    send(req, code, "application/json;charset=utf-8", value.toString().getBytes(UTF_8));
  }

  static String header(HttpExchange req, String key) {
    return Objects.toString(req.getRequestHeaders().getFirst(key), "");
  }

  static JSONObject input(HttpExchange req, boolean post) throws IOException {
    if (post) {
      allow(header(req, "Content-Type").startsWith("application/json"));
      byte[] bytes = req.getRequestBody().readNBytes(6000001);
      if (bytes.length > 6000000) throw new Fault(413, "Upload too large");
      return new JSONObject(new String(bytes, UTF_8));
    }
    var q = obj();
    String raw = req.getRequestURI().getRawQuery();
    if (raw != null)
      for (String pair : raw.split("&")) {
        var a = pair.split("=", 2);
        if (a.length == 2) q.put(URLDecoder.decode(a[0], UTF_8), URLDecoder.decode(a[1], UTF_8));
      }
    return q;
  }

  static void handle(HttpExchange req) throws IOException {
    try (req) {
      var h = req.getResponseHeaders();
      h.set("Cache-Control", "no-store");
      h.set("X-Content-Type-Options", "nosniff");
      h.set(
          "Content-Security-Policy",
          "default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline';"
              + " frame-ancestors 'none'; base-uri 'none'");
      h.set("Referrer-Policy", "no-referrer");
      if (!pool.tryAcquire()) {
        json(req, 429, obj("error", "Busy"));
        return;
      }
      try {
        String path = req.getRequestURI().getPath();
        if (!path.startsWith("/api/v1/")) {
          String file = path.substring(1);
          if (file.isBlank()) file = "index.html";
          if (!shared.contains(file) && !Set.of("index.html", "desk.css", "desk.js").contains(file))
            throw new Fault(404, "Not found");
          String type =
              file.endsWith("svg")
                  ? "image/svg+xml"
                  : file.endsWith(".js")
                      ? "text/javascript"
                      : file.endsWith(".css") ? "text/css" : "text/html";
          Path location =
              shared.contains(file)
                  ? Path.of("frontend", file)
                  : Path.of(file.equals("desk.js") ? "app/target" : "app/ui", file);
          send(req, 200, type + ";charset=utf-8", Files.readAllBytes(location));
          return;
        }
        boolean post = req.getRequestMethod().equals("POST");
        if (!post && !req.getRequestMethod().equals("GET")) throw new Fault(405, "Use GET or POST");
        path = path.substring(8);
        String bucket =
            System.currentTimeMillis() / 60000
                + "/"
                + req.getRemoteAddress().getAddress()
                + "/"
                + path.equals("login");
        if (limits.size() > 2000)
          limits.keySet().removeIf(k -> !k.startsWith(System.currentTimeMillis() / 60000 + "/"));
        if (limits.computeIfAbsent(bucket, k -> new AtomicInteger()).incrementAndGet()
            > (path.equals("login") ? 30 : 400)) throw new Fault(429, "Try again in one minute");
        JSONObject body = input(req, post);
        try (Db d = new Db(Instant.now())) {
          Object out = route(req, d, path, body, post);
          d.commit();
          if (out instanceof byte[] bytes) send(req, 200, "application/octet-stream", bytes);
          else json(req, 200, out);
        }
      } catch (Fault e) {
        json(req, e.status, obj("error", e.getMessage(), "status", e.status));
      } catch (JSONException | DateTimeException | IllegalArgumentException e) {
        json(req, 422, obj("error", "Invalid input", "status", 422));
      } catch (IOException disconnected) {
        if (req.getResponseCode() < 0) throw disconnected;
      } catch (Exception ex) {
        if (ex instanceof SQLException e
            && e.getSQLState() != null
            && e.getSQLState().startsWith("23")) {
          json(req, 409, obj("error", "Conflicting or invalid record", "status", 409));
          return;
        }
        System.err.println(
            ex.getClass().getSimpleName()
                + " at "
                + Arrays.stream(ex.getStackTrace())
                    .filter(x -> x.getClassName().startsWith("desk."))
                    .findFirst()
                    .orElse(null));
        json(req, 500, obj("error", "Operation failed", "status", 500));
      } finally {
        pool.release();
      }
    }
  }

  static Object route(HttpExchange req, Db d, String path, JSONObject body, boolean post)
      throws Exception {
    if (path.equals("info"))
      return obj(
          "demo",
          demo,
          "entra",
          d.cfg("connectors").optBoolean("entra"),
          "org",
          take(d.cfg("organization"), "name", "theme", "logo", "favicon", "zone"));
    if (path.equals("login") && post) return Admin.login(d, body);
    String token = header(req, "Authorization").replaceFirst("^Bearer ", "");
    if (path.equals("oidc/start") && post) return Identity.start(d);
    if (path.equals("oidc/callback") && post) return Identity.callback(d, body);
    if (post && Set.of("monitoring", "inbound").contains(path))
      return Connectors.receive(d, path, token, body);
    Admin.auth(d, token);
    if (path.startsWith("external/")) {
      allow(d.cfg("connectors").optBoolean("rest"));
      path = path.substring(9);
      allow(path.equals("records") || path.startsWith("records/"));
      d.source = "rest";
      d.run(
          "insert into connectors(channel,event,actor,at,outcome) values('rest',?,?,?,'accepted')",
          UUID.randomUUID().toString(),
          d.actor,
          d.now);
    }
    if (path.startsWith("data/") && post) return Data.api(d, path, body);
    if (path.equals("executive")) return Analytics.executive(d, body);
    if (path.equals("metrics")) return obj("rows", Analytics.metrics(d, body));
    if (path.startsWith("reports/")) {
      if (path.startsWith("reports/download/")) return Distribution.download(d, path.substring(17));
      allow(post || path.equals("reports/summary"));
      return Distribution.api(d, path, body);
    }
    if (path.equals("logout") && post) {
      d.run("delete from sessions where token=?", hash(token));
      return obj();
    }
    if (path.equals("me")) return Admin.me(d);
    if (path.equals("audit") || path.equals("admin") || path.startsWith("admin/"))
      return Admin.handle(d, path, body, post);
    if (path.equals("suggest")) return Desk.suggest(d, body);
    if (path.equals("calendar") && !post) return Progress.calendar(d);
    if (path.equals("progress") && !post) return obj("rows", Progress.updates(d, null));
    if (path.startsWith("trace/")) return Operations.trace(d, path.substring(6));
    if (path.equals("dashboard")) return Reports.summary(d, body);
    if (path.equals("catalog") || path.startsWith("catalog/"))
      return Catalog.handle(d, path, body, post);
    if (path.startsWith("files/")) {
      String id = path.substring(6);
      var file =
          d.one(
              "select f.name,f.record,c.private,f.field_key from files f join replies c on"
                  + " f.reply=c.id where f.id=?::uuid",
              id);
      allow(file != null);
      var r = Desk.get(d, file.getString("record"), false);
      allow(
          Desk.visible(d, r)
              && (!file.getBoolean("private") || Desk.staff(d, r))
              && Desk.canReadFile(d, r, file.optString("field_key")));
      req.getResponseHeaders()
          .set("Content-Disposition", "attachment; filename=\"" + file.getString("name") + "\"");
      try (var st = d.statement("select content from files where id=?::uuid", id);
          var rs = st.executeQuery()) {
        rs.next();
        return rs.getBytes(1);
      }
    }
    if (path.equals("records")) {
      if (!post) return Desk.list(d, body);
      String id = Desk.create(d, body, header(req, "Idempotency-Key"));
      return Desk.detail(d, id);
    }
    if (path.startsWith("records/")) {
      String id = path.substring(8);
      if (post) {
        Desk.act(d, id, body);
        if (!Desk.visible(d, Desk.get(d, id, false))) return obj("transferred", true);
      }
      return Desk.detail(d, id);
    }
    throw new Fault(404, "Unknown route");
  }

  public static void main(String[] args) throws Exception {
    String mode = args.length == 0 ? "web" : args[0];
    if (mode.equals("web") || mode.equals("migrate")) {
      migrate();
      try (var d = new Db(Instant.now())) {
        Admin.seed(d);
        d.commit();
      }
      if (mode.equals("migrate")) return;
      var http =
          HttpServer.create(
              new InetSocketAddress(
                  env("ITSM_HOST", "127.0.0.1"), Integer.parseInt(env("ITSM_PORT", "8090"))),
              0);
      http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
      http.createContext("/", Server::handle);
      http.start();
      System.out.println("Service center listening on " + http.getAddress());
      return;
    }
    check(Set.of("scheduler", "worker").contains(mode), "Invalid process type");
    while (true) {
      boolean more = false;
      try (var d = new Db(Instant.now())) {
        d.run(
            "insert into heartbeats values(?,?) on conflict(service) do update set"
                + " checked=excluded.checked where heartbeats.checked < excluded.checked-interval"
                + " '10 seconds'",
            mode,
            d.now);
        if (mode.equals("scheduler")) Messages.schedule(d);
        else more = Messages.process(d);
        d.commit();
      } catch (Exception e) {
        System.err.println(mode + " failed: " + e.getClass().getSimpleName());
      }
      if (!more) Thread.sleep(mode.equals("scheduler") ? 30000 : 2000);
    }
  }
}
