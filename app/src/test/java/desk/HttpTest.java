package desk;

import static desk.Db.*;
import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.*;
import java.util.*;
import org.json.*;
import org.junit.jupiter.api.*;

class HttpTest extends Fixture {
  HttpServer server;
  HttpClient client = HttpClient.newHttpClient();
  String baseUrl;

  void start() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", Server::handle);
    server.start();
    baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1/";
  }

  @AfterEach
  void stop() {
    if (server != null) server.stop(0);
  }

  JSONObject call(String token, String path, JSONObject input, int expected) throws Exception {
    var req =
        HttpRequest.newBuilder(URI.create(baseUrl + path))
            .header("Authorization", "Bearer " + token)
            .header("Idempotency-Key", "example-" + path);
    if (input != null)
      req.header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(input.toString()));
    var res = client.send(req.build(), HttpResponse.BodyHandlers.ofString());
    assertEquals(expected, res.statusCode(), path + " " + res.body());
    return new JSONObject(res.body());
  }

  String login(String who) throws Exception {
    return call("", "login", obj("demo", true, "id", who), 200).getString("token");
  }

  @Test
  void scopedRestAndRestart() throws Exception {
    start();
    String alex = login("alex"), sam = login("sam"), admin = login("admin"), tech = login("tech");
    String path = "external/records";
    var input =
        obj(
            "kind",
            "INC",
            "service",
            "Network",
            "title",
            "Fictional outage",
            "impact",
            "High",
            "urgency",
            "High",
            "description",
            "Restricted");
    call("", path, input, 401);
    var r = call(alex, path, input, 200);
    assertEquals(r.getString("id"), call(alex, path, input, 200).getString("id"));
    String ticket = r.getString("id");
    call(alex, path, copy(input).put("title", "Different"), 409);
    var body =
        obj(
            "action",
            "note",
            "text",
            "Internal",
            "version",
            1,
            "file",
            obj("name", "private.txt", "content", "VGVzdA=="));
    var updated = call(tech, path + "/" + ticket, body, 200);
    String file = "files/" + updated.getJSONArray("replies").getJSONObject(0).getString("fileid");
    call(tech, path + "/" + ticket, body, 409);
    for (String account : List.of(sam, admin)) {
      call(account, path + "/" + ticket, null, 403);
      call(account, "records/" + ticket, null, 403);
      assertEquals(0, call(account, path + "?q=Fictional", null, 200).getInt("total"));
      call(account, "dashboard", null, 403);
      call(account, file, null, 403);
    }
    call(sam, "admin/preview", obj("template", "private"), 403);
    call(alex, file, null, 403);
    var row = call(alex, path + "/" + ticket, null, 200);
    assertTrue(row.getJSONArray("replies").isEmpty());
    var cfg = call(admin, "admin", null, 200).getJSONArray("settings");
    JSONObject modules = null;
    for (Object item : cfg)
      if (((JSONObject) item).getString("name").equals("modules")) modules = (JSONObject) item;
    modules.getJSONObject("value").put("INC", false);
    modules.put("reason", "Pause");
    call(admin, "admin", modules, 200);
    call(sam, path, input, 422);
    modules.put("version", 2);
    modules.getJSONObject("value").put("INC", true);
    call(admin, "admin", modules, 200);
    server.stop(0);
    start();
    assertEquals(
        updated.getJSONObject("data").getJSONObject("sla").getString("finishDue"),
        call(tech, path + "/" + ticket, null, 200)
            .getJSONObject("data")
            .getJSONObject("sla")
            .getString("finishDue"));
    assertEquals(
        file,
        "files/"
            + call(tech, path + "/" + ticket, null, 200)
                .getJSONArray("replies")
                .getJSONObject(0)
                .getString("fileid"));
    assertTrue(call(admin, "audit?object=modules", null, 200).getJSONArray("rows").length() >= 2);
    call(sam, path, input, 200);
  }
}
