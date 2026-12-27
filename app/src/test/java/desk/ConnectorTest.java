package desk;

import static desk.Db.*;
import static org.junit.jupiter.api.Assertions.*;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.time.*;
import java.util.*;
import org.json.*;
import org.junit.jupiter.api.Test;

class ConnectorTest extends Fixture {
  @Test
  void monitoringAndInbound() throws Exception {
    var settings = d.cfg("connectors").put("monitoring", true).put("inbound", true);
    d.run("update settings set value=? where name='connectors'", settings);
    String key = random();
    Connectors.monitor = key;
    Connectors.mail = key;
    var alert = obj("source", "training", "event", "a", "title", "Error", "severity", "critical");
    assertThrows(Fault.class, () -> Connectors.accept(d, "monitoring", "wrong", alert));
    var id = Connectors.accept(d, "monitoring", key, alert).getString("id");
    assertTrue(Connectors.accept(d, "monitoring", key, alert).getBoolean("duplicate"));
    assertEquals(
        id, Connectors.accept(d, "monitoring", key, alert.put("event", "b")).getString("id"));
    Connectors.accept(d, "monitoring", key, alert.put("event", "c").put("severity", "recovery"));
    assertEquals("New", Desk.get(d, id, false).getString("state"));
    var msg =
        obj(
            "sender",
            "alex@example.test",
            "verified",
            true,
            "event",
            "m1",
            "text",
            "Issue",
            "subject",
            "Support");
    assertThrows(Fault.class, () -> Connectors.accept(d, "inbound", "bad", msg));
    var ticket = Connectors.accept(d, "inbound", key, msg).getString("id");
    msg.put("event", "m2").put("replyTo", "m1");
    assertEquals(ticket, Connectors.accept(d, "inbound", key, msg).getString("id"));
    assertTrue(Connectors.accept(d, "inbound", key, msg).getBoolean("duplicate"));
    assertEquals(
        "quarantined",
        Connectors.accept(
                d, "inbound", key, msg.put("sender", "sam@example.test").put("event", "m3"))
            .getString("outcome"));
    assertEquals(
        "suppressed",
        Connectors.accept(d, "inbound", key, msg.put("automatic", true).put("event", "m4"))
            .getString("outcome"));
  }

  @Test
  void localEntra() throws Exception {
    var key = new RSAKeyGenerator(2048).keyID("fixture").generate();
    var s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    String old = Identity.authority;
    Identity.authority = "http://127.0.0.1:" + s.getAddress().getPort() + "/test";
    Identity.client = "local";
    Identity.tenant = "test";
    Identity.secret = random();
    String[] token = {""};
    s.createContext(
        "/",
        req -> {
          try (req) {
            String path = req.getRequestURI().getPath();
            var value =
                path.endsWith("keys")
                    ? obj("keys", arr(new JSONObject(key.toPublicJWK().toJSONString())))
                    : path.endsWith("token")
                        ? obj("id_token", token[0])
                        : obj("issuer", Identity.authority + "/v2.0");
            Server.json(req, 200, value);
          }
        });
    s.start();
    try {
      Identity.test();
      var mapping =
          obj(
              "A",
              obj("roles", arr("agent", "admin"), "groups", arr("IT"), "modules", arr("REQ")),
              "B",
              obj("roles", arr("requester")));
      var settings = d.cfg("connectors").put("entra", true).put("groupMapping", mapping);
      d.run("update settings set value=? where name='connectors'", settings);
      for (String group : List.of("A", "B", "C")) {
        var start = Identity.start(d);
        String nonce = d.one("select nonce from oidc_states").getString("nonce");
        var claims =
            new JWTClaimsSet.Builder()
                .issuer(Identity.authority + "/v2.0")
                .audience("local")
                .subject("case")
                .issueTime(Date.from(d.now))
                .expirationTime(Date.from(d.now.plusSeconds(70)))
                .claim("oid", "account")
                .claim("tid", "test")
                .claim("nonce", nonce)
                .claim("groups", List.of(group))
                .build();
        var jwt =
            new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("fixture").build(), claims);
        jwt.sign(new RSASSASigner(key));
        token[0] = jwt.serialize();
        var response = Identity.callback(d, start.put("code", "local"));
        if (!group.equals("C")) {
          assertFalse(d.role("admin"));
          assertEquals(group.equals("A"), d.group("IT"));
          assertTrue(response.has("token"));
        } else {
          assertTrue(response.getBoolean("denied"));
          assertEquals(0, count("sessions"));
        }
        assertThrows(Fault.class, () -> Identity.callback(d, start));
      }
    } finally {
      s.stop(0);
      Identity.authority = old;
    }
  }
}
