package desk;

import static desk.Db.*;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.*;
import java.net.*;
import java.net.http.*;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import javax.crypto.spec.SecretKeySpec;
import org.json.*;

class Identity {
  static String tenant = env("ITSM_TENANT", ""),
      client = env("ITSM_CLIENT", ""),
      secret = env("ITSM_CLIENT_SECRET", "");
  static String authority = "https://login.microsoftonline.com/" + tenant;
  static String redirect = env("ITSM_BASE", "http://127.0.0.1:8090") + "/";
  static final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

  static String form(JSONObject obj) {
    return obj.keySet().stream()
        .map(k -> k + "=" + URLEncoder.encode(obj.getString(k), UTF_8))
        .collect(Collectors.joining("&"));
  }

  static JSONObject request(String endpoint, JSONObject fields) throws Exception {
    var req =
        HttpRequest.newBuilder(URI.create(authority + endpoint)).timeout(Duration.ofSeconds(8));
    if (fields != null)
      req.header("Content-Type", "application/x-www-form-urlencoded")
          .POST(HttpRequest.BodyPublishers.ofString(form(fields)));
    var res = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() != 200) throw new Fault(401, "Provider rejected request");
    return new JSONObject(res.body());
  }

  static void test() throws Exception {
    check(
        !tenant.isBlank() && !client.isBlank() && !secret.isBlank(),
        "Configure Entra environment first");
    var discovery = request("/v2.0/.well-known/openid-configuration", null);
    check(discovery.getString("issuer").equals(authority + "/v2.0"), "Tenant issuer mismatch");
    check(
        !JWKSet.parse(request("/discovery/v2.0/keys", null).toString()).getKeys().isEmpty(),
        "No signing keys");
  }

  static JSONObject start(Db d) throws Exception {
    allow(d.cfg("connectors").optBoolean("entra"));
    String state = random(), nonce = random(), verifier = random();
    String challenge =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(UTF_8)));
    d.run(
        "insert into oidc_states values(?,?,?,?)",
        hash(state),
        nonce,
        verifier,
        d.now.plusSeconds(300));
    return obj(
        "state",
        state,
        "url",
        authority
            + "/oauth2/v2.0/authorize?"
            + form(
                obj(
                    "client_id",
                    client,
                    "redirect_uri",
                    redirect,
                    "response_type",
                    "code",
                    "scope",
                    "openid profile",
                    "nonce",
                    nonce,
                    "state",
                    state,
                    "code_challenge",
                    challenge,
                    "code_challenge_method",
                    "S256")));
  }

  static JSONObject callback(Db d, JSONObject input) throws Exception {
    var cfg = d.cfg("connectors");
    allow(cfg.optBoolean("entra"));
    String state = hash(need(input, "state"));
    var row =
        d.one("select * from oidc_states where state=? and expires>? for update", state, d.now);
    allow(row != null);
    d.run("delete from oidc_states where state=?", state);
    var response =
        request(
            "/oauth2/v2.0/token",
            obj(
                "client_id",
                client,
                "client_secret",
                secret,
                "grant_type",
                "authorization_code",
                "code",
                need(input, "code"),
                "redirect_uri",
                redirect,
                "code_verifier",
                row.getString("verifier")));
    var jwt = SignedJWT.parse(response.getString("id_token"));
    allow(jwt.getHeader().getAlgorithm().equals(JWSAlgorithm.RS256));
    var key =
        JWKSet.parse(request("/discovery/v2.0/keys", null).toString())
            .getKeyByKeyId(jwt.getHeader().getKeyID());
    allow(key != null && jwt.verify(new RSASSAVerifier(key.toRSAKey())));
    var c = jwt.getJWTClaimsSet();
    allow(
        (authority + "/v2.0").equals(c.getIssuer())
            && List.of(client).equals(c.getAudience())
            && tenant.equals(c.getStringClaim("tid"))
            && row.getString("nonce").equals(c.getStringClaim("nonce"))
            && c.getExpirationTime() != null
            && c.getExpirationTime().toInstant().isAfter(d.now)
            && c.getIssueTime() != null
            && !c.getIssueTime().toInstant().isAfter(d.now.plusSeconds(60))
            && c.getSubject() != null
            && (c.getNotBeforeTime() == null || !c.getNotBeforeTime().toInstant().isAfter(d.now)));
    String oid = c.getStringClaim("oid");
    allow(oid != null && !oid.isBlank());
    String id = "oid_" + hash(tenant + "/" + oid).substring(0, 32);
    var mapping = cfg.getJSONObject("groupMapping");
    var grants = obj("roles", arr(), "groups", arr(), "modules", arr());
    var groups = c.getStringListClaim("groups");
    if (groups != null)
      for (String g : groups)
        if (mapping.has(g)) {
          var rights = mapping.getJSONObject(g);
          for (String field : grants.keySet())
            for (Object value : rights.optJSONArray(field, arr()))
              if (!value.equals("admin") && !contains(grants.getJSONArray(field), value))
                grants.append(field, value);
        }
    d.run("delete from sessions where actor=?", id);
    var old = d.person(id);
    if (grants.getJSONArray("roles").isEmpty() || old != null && !old.optBoolean("active")) {
      d.audit(id, "entraDenied", "No active access mapping", null, null);
      return obj("denied", true);
    }
    d.run(
        """
        insert into people(id,name,email,profile) values(?,?,?,?)
        on conflict(id) do update set profile=excluded.profile,revision=people.revision+1
        """,
        id,
        id,
        id + "@example.test",
        grants);
    d.audit(
        id,
        "entraMapping",
        "Tenant group mapping",
        old == null ? null : old.opt("profile"),
        grants);
    d.run(
        "insert into connectors(channel,event,actor,at,outcome) values('entra',?,?,?,'accepted')",
        state,
        id,
        d.now);
    return Admin.session(d, id);
  }

  static void otp(Db d, String id, String code) throws Exception {
    String secret = env("ITSM_MFA_" + id.toUpperCase(Locale.ROOT), "");
    if (secret.isEmpty()) return;
    var gen = new TimeBasedOneTimePasswordGenerator();
    var key = new SecretKeySpec(Base64.getDecoder().decode(secret), gen.getAlgorithm());
    long slot = d.now.getEpochSecond() / 30;
    String expected = String.format("%06d", gen.generateOneTimePassword(key, d.now));
    allow(
        MessageDigest.isEqual(expected.getBytes(UTF_8), code.getBytes(UTF_8))
            && d.run(
                    "update people set otp_step=? where id=? and (otp_step is null or otp_step<?)",
                    slot,
                    id,
                    slot)
                == 1);
  }
}
