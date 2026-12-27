package desk;

import static desk.Db.*;

import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.json.*;

/**
 * Opt-in training history for a local V5 demo. Run only from the test classpath. All work is
 * submitted through the service layer with the import notification policy.
 */
public final class TrainingHistory {
  private static final String SERIES = "training-history-v1/";
  private static final UUID BATCH = UUID.nameUUIDFromBytes(SERIES.getBytes(StandardCharsets.UTF_8));
  private static final ZoneId CENTRAL = ZoneId.of("America/Chicago");
  private static final String[] SITES =
      ("HQ|Branch|Alder Grove|Blue Heron|Cedar Ridge|Cottonwood Park|East Landing|Fox Run|Glen"
              + " Harbor|Hawthorn Square|Iris Hill|Juniper Bend|Kingfisher Point|Lake Arbor|Meadow"
              + " Park|North Terrace|Oak Hollow|Prairie Crossing|Quail Creek|Riverwalk|South"
              + " Commons|Timber Lane|Union Plaza|Vista Ridge|West Orchard|Willow Bay|Aspen"
              + " Fields|Brookside|Copper Mill|Deer Trail|Elm Heights|Fairview Court|Granite"
              + " Falls|Harvest Junction|Maple Bluff")
          .split("[|]");
  private static final String[] FIRST =
      ("Avery Bela Carmen Devon Elliot Fatima Grace Harper Idris Joy Kai Lucia Milo Nina Omar Priya"
              + " Quinn Remy Sasha Tomas Uma Vincent Willa Xander Yasmin Zoe Jules")
          .split(" ");
  private static final String[] LAST =
      ("Allen Brooks Castillo Diaz Ellis Farah Greene Hart Iyer Jones Kim Lewis Martin Nguyen Owens"
              + " Patel Rivera Shah")
          .split(" ");
  private static final String[] AGENTS = {"tech", "reviewer", "lead"};

  private final Db db;
  private final LocalDate through;
  private final YearMonth first;
  private final Instant cutoff;
  private final List<List<String>> staff = new ArrayList<>();
  private final Map<String, Integer> counts = new TreeMap<>();
  private final Map<String, String> devices = new HashMap<>();
  // Fixed seed, independent of the month and department rotation.
  private final Random examples = new Random(4637);
  private int serial;
  private int site;

  private TrainingHistory(Db db, LocalDate through) {
    this.db = db;
    this.through = through;
    first = YearMonth.from(through).minusMonths(2);
    cutoff = at(through, 16, 30);
  }

  public static void main(String[] args) throws Exception {
    if (args.length != 2 || !args[0].equals("--through"))
      throw new IllegalArgumentException("Specify --through YYYY-MM-DD (Chicago time)");
    check(
        demo
            && url.matches(
                "jdbc:postgresql://127[.]0[.]0[.]1:[0-9]+/(desk|historycheck_[a-f0-9]+)"),
        "Requires a local training database");
    try (var db = new Db(Instant.now())) {
      db.run("set transaction isolation level repeatable read");
      db.run("set local lock_timeout='5s'");
      db.one("select pg_advisory_xact_lock(816204)");
      var done = db.one("select result from import_log where batch=?", BATCH);
      if (done != null) {
        System.out.println("Already loaded. No changes. " + done);
        return;
      }
      var seed = new TrainingHistory(db, LocalDate.parse(args[1]));
      seed.run();
      db.commit();
      System.out.println("Committed " + seed.counts);
    }
  }

  private void run() throws Exception {
    check(
        !cutoff.isAfter(db.now) && through.getDayOfMonth() >= 20,
        "Use a completed training day on or after the 20th");
    check(
        db.one("select 1 from settings where name='sampleArticles'") != null,
        "Missing demo marker");
    check(
        db.one("select count(*) n from people").getInt("n") == Admin.training.size(),
        "Expected original training roster");
    for (String id : Admin.training) {
      var p = db.person(id);
      check(
          p != null && p.getBoolean("active") && p.getString("email").endsWith("@example.test"),
          "Expected synthetic identities");
    }
    check(
        db.one(
                "select 1 from surveys where score is null and not reminded and due<=? and"
                    + " expires>? limit 1",
                cutoff,
                first.atDay(1).atStartOfDay(CENTRAL).toInstant())
            == null,
        "Training run would overlap pending survey delivery");
    check(
        db.one("select 1 from work where external_id like ? limit 1", SERIES + "%") == null,
        "Existing training series");
    check(
        db.one(
                "select 1 from catalog where item in ('laptop','onboarding') and revision<>1 and"
                    + " status='Published'")
            == null,
        "Use the original training workflows");
    db.assume("admin", "import");
    var cfg = db.one("select * from settings where name='organization' for update");
    var org = cfg.getJSONObject("value");
    check(
        org.getString("zone").equals(CENTRAL.toString())
            && org.getJSONArray("locations").similar(arr("HQ", "Branch")),
        "This fixture needs the original demo location list");
    org.put("locations", new JSONArray(Arrays.asList(SITES)));
    Admin.handle(
        db,
        "admin",
        obj(
            "name",
            "organization",
            "value",
            org,
            "version",
            cfg.getInt("version"),
            "reason",
            "Add fictional sites for three months of training data"),
        true);
    roster();
    for (site = 0; site < SITES.length; site++) {
      var people = staff.get(site);
      for (int j = 0; j < people.size(); j++) employee(people.get(j), j);
      branch();
      if ((site + 1) % 5 == 0)
        System.out.println("Prepared " + (site + 1) + " locations " + counts);
    }
    extras();
    check(
        counts.equals(Map.of("AST", 630, "INC", 630, "REQ", 175, "CHG", 84, "PRB", 35)),
        "Unexpected batch totals " + counts);
    check(db.one("select count(*) n from people").getInt("n") == 500, "Incorrect roster");
    var grouped =
        db.rows(
            """
            select kind,count(*) n,count(distinct data->>'location') places,
                count(distinct date_trunc('month',created at time zone 'America/Chicago')) months,
                min(created) oldest,max(updated) newest from work where external_id like ? group by kind order by kind
            """,
            SERIES + "%");
    check(grouped.length() == 5, "Missing module");
    check(
        db.one(
                """
                select 1 from work where kind='INC' and external_id like ?
                group by date_trunc('month',created at time zone 'America/Chicago')
                having count(distinct priority) < 4 or count(distinct service) < 3
                """,
                SERIES + "%")
            == null,
        "Incomplete incident mix");
    check(
        db.one(
                """
                select 1 from work w join people p on p.id=w.requester
                where w.external_id like ? and w.kind in ('INC','REQ') and
                w.data->>'location' is distinct from p.profile->>'location' limit 1
                """,
                SERIES + "%")
            == null,
        "Wrong requester location");
    check(
        db.one(
                """
                select 1 from edges e join work i on i.id=e.src join work a on a.id=e.dst
                where i.kind='INC' and a.kind='AST' and i.external_id like ? and not exists
                (select 1 from custody c where c.asset=a.id and c.assigned<=i.created) limit 1
                """,
                SERIES + "%")
            == null,
        "Incident predates equipment assignment");
    for (Object value : grouped) {
      var row = (JSONObject) value;
      check(
          counts.get(row.getString("kind")) == row.getInt("n")
              && row.getInt("places") == 35
              && row.getInt("months") == 3,
          "Coverage failed " + row);
      check(
          !time(row.getString("oldest")).isBefore(first.atDay(1).atStartOfDay(CENTRAL).toInstant())
              && !time(row.getString("newest")).isAfter(cutoff),
          "Record outside rehearsal window " + row);
    }
    check(
        db.one(
                "select 1 from notices n join work w on w.id=n.ref where w.external_id like ? limit"
                    + " 1",
                SERIES + "%")
            == null,
        "Unexpected delivery during import");
    check(
        db.one(
                "select 1 from history h join work w on h.object_id=w.id where w.external_id like ?"
                    + " and (h.at<w.created or h.at>?) limit 1",
                SERIES + "%",
                cutoff)
            == null,
        "Audit event out of range");
    check(
        db.one(
                "select 1 from tasks t join work w on w.id=t.record where w.external_id like ? and"
                    + " w.state='Closed' and t.mandatory and t.status<>'Done' limit 1",
                SERIES + "%")
            == null,
        "Unfinished required task");
    db.now = Instant.now();
    db.assume("admin", "import");
    var result =
        obj(
            "series",
            SERIES,
            "through",
            through.toString(),
            "locations",
            SITES.length,
            "addedPeople",
            486,
            "counts",
            new JSONObject(counts));
    db.run("insert into import_log values(?,?,?,?)", BATCH, db.actor, db.now, result);
    db.audit(BATCH.toString(), "import", "Synthetic training history", null, result);
    System.out.println(grouped.toString(2));
  }

  private void roster() throws Exception {
    db.now = at(first.atDay(1), 6, 0);
    for (String name : SITES) staff.add(new ArrayList<>());
    staff.get(0).add("alex");
    for (int i = 0; i < 486; i++) {
      int s = (i + 1) % SITES.length;
      var group = staff.get(s);
      String name = FIRST[i % FIRST.length] + " " + LAST[i / FIRST.length];
      String id = "sample_" + name.toLowerCase(Locale.ROOT).replace(' ', '_');
      var profile =
          obj(
              "roles",
              arr("requester"),
              "groups",
              arr(),
              "modules",
              arr(),
              "location",
              SITES[s],
              "department",
              group.size() >= 5 && i % 4 == 0 ? "Technology" : "Operations",
              "manager",
              "manager");
      Admin.handle(
          db,
          "admin/account",
          obj(
              "id",
              id,
              "name",
              name,
              "email",
              id + "@example.test",
              "active",
              true,
              "profile",
              profile,
              "reason",
              "Fictional employee for service desk training"),
          true);
      group.add(id);
    }
    for (String id : new TreeSet<>(Admin.training)) if (!id.equals("alex")) staff.get(0).add(id);
  }

  private Instant at(LocalDate date, int hour, int minute) {
    return date.atTime(hour, minute).atZone(CENTRAL).toInstant();
  }

  private LocalDate day(int month, int key, int margin) {
    YearMonth ym = first.plusMonths(month);
    int last = month == 2 ? through.getDayOfMonth() : ym.lengthOfMonth();
    var choices =
        ym.atDay(1)
            .datesUntil(ym.atDay(last - margin).plusDays(1))
            .filter(dt -> dt.getDayOfWeek().getValue() <= 5)
            .toList();
    return choices.get(Math.floorMod(key, choices.size()));
  }

  private void later(int minutes) {
    db.now = db.now.plusSeconds(60L * minutes);
  }

  private void user(String who) throws SQLException {
    if (!who.equals(db.actor)) db.assume(who, "import");
  }

  private String create(String actor, JSONObject input) throws SQLException {
    user(actor);
    String kind = input.getString("kind");
    String key = SERIES + kind + "/" + counts.merge(kind, 1, Integer::sum);
    String id = Desk.create(db, input, key);
    db.run(
        "update work set external_id=?,data=data||?::jsonb where id=?",
        key,
        obj("location", SITES[site]),
        id);
    return id;
  }

  private void act(String who, String id, String action, Object... args) throws SQLException {
    user(who);
    int version = db.one("select version from work where id=?", id).getInt("version");
    Desk.act(db, id, obj(args).put("action", action).put("version", version));
  }

  private void vote(String id, String who, String decision, String reason) throws SQLException {
    user(who);
    Catalog.decide(
        db, obj("record", id, "stage", 1, "voter", who, "decision", decision, "reason", reason));
  }

  private void confirm(String who, String id, int k) throws SQLException {
    later(24 + k % 97);
    act(who, id, "confirm");
    if (k % 5 < 3) {
      later(10 + k % 38);
      int score = k % 19 == 0 ? 2 : k % 11 == 0 ? 3 : k % 3 == 0 ? 4 : 5;
      String comment =
          switch (score) {
            case 2 -> "I had to follow up twice for a status update.";
            case 3 -> "It works now. A clearer timeline would have helped.";
            case 4 -> "The instructions were easy to follow.";
            default -> "Thank you for checking that everything was working.";
          };
      Catalog.handle(
          db, "catalog/rate", obj("record", id, "score", score, "comment", comment), true);
    }
  }

  private String inventory(String type, String model, String service, int cost, int seats)
      throws SQLException {
    int n = ++serial;
    String tag = String.format(Locale.ROOT, "LAB-%02d-%04d", site + 1, n);
    var purchase = db.now.atZone(CENTRAL).toLocalDate().minusDays(2);
    var expiry = n % 8 == 0 ? through.plusDays(n % 89 + 1) : purchase.plusYears(3);
    var item =
        obj(
            "kind",
            "AST",
            "team",
            "IT",
            "title",
            model + " · " + tag + " · " + SITES[site],
            "tag",
            tag,
            "serial",
            "SIM-" + (310000 + n),
            "type",
            type,
            "class",
            seats > 0 ? "Software" : type,
            "criticality",
            service.equals("Workplace") ? "Medium" : "High",
            "vendor",
            seats > 0 ? "Juniper Office Tools" : "Summit Equipment",
            "model",
            model,
            "location",
            SITES[site],
            "service",
            service,
            "cost",
            cost,
            "purchased",
            purchase.toString());
    if (seats > 0) item.put("seats", seats).put("renewal", purchase.plusYears(1).toString());
    else item.put("warranty", expiry.toString());
    String id = create(AGENTS[n % AGENTS.length], item);
    later(25 + n % 12);
    act("tech", id, "receive");
    later(18);
    act("tech", id, "stock");
    return id;
  }

  private void employee(String person, int slot) throws SQLException {
    int k = examples.nextInt(100000) + 1;
    int m = (site + slot) % 3;
    LocalDate base = day(m, site * 7 + slot * 11, 9);
    db.now = at(base, 7, slot % 28);
    boolean request = slot < 5;
    boolean pending = slot == 1 && site < 12;
    boolean returned = slot == 2 && site % 7 == 3;
    boolean cancelled = slot == 3 && site % 9 == 2;
    boolean onboarding = slot == 4;
    boolean laptop =
        request ? !(pending || returned || cancelled || onboarding && site % 3 == 0) : k % 5 != 0;
    String asset =
        inventory(
            laptop ? "Laptop" : "Desktop",
            laptop ? (k % 2 == 0 ? "Summit 14 Pro" : "Summit Air 15") : "Summit Mini 8",
            "Workplace",
            laptop ? 1250 + k % 7 * 30 : 895,
            0);
    devices.put(person, asset);
    if (!request || pending || returned || cancelled)
      act("tech", asset, "assign", "custodian", person);
    if (request) {
      if (pending) db.now = at(through.minusDays(site < 6 ? 2 : 4), 9, 8 + site);
      else db.now = at(base, 9, k % 50);
      boolean ship = k % 3 == 1;
      var answers =
          onboarding
              ? obj(
                  "start",
                  base.plusDays(8).toString(),
                  "department",
                  "Operations",
                  "manager",
                  "manager",
                  "laptop",
                  laptop)
              : obj("delivery", ship ? "Ship" : "Pickup");
      if (!onboarding && ship)
        answers.put("address", SITES[site] + " · Equipment receiving, bay " + (k % 4 + 1));
      String req =
          create(
              person,
              obj("kind", "REQ", "item", onboarding ? "onboarding" : "laptop", "answers", answers));
      later(11 + k % 49);
      act("tech", req, "claim");
      later(6 + k % 26);
      act(
          "tech",
          req,
          "reply",
          "text",
          onboarding
              ? "The account and badge checklist is ready for manager review."
              : "We checked availability. Your manager can now review the order.");
      if (cancelled) {
        later(35);
        act(person, req, "cancel", "reason", "The team has a spare device available.");
      } else if (returned) {
        later(50);
        vote(req, "manager", "Reject", "Existing workstation is within the replacement cycle.");
      } else if (!pending || site >= 6) {
        later(42 + k % 97);
        vote(
            req,
            "manager",
            "Approve",
            onboarding
                ? "Start date confirmed with the hiring team."
                : "Replacement is within the approved equipment budget.");
        if (pending) {
          if (site % 2 == 0) {
            later(55);
            act(
                "tech",
                req,
                "hold",
                "requesterWait",
                true,
                "reason",
                "Please confirm the collection contact.",
                "nextReview",
                cutoff.plusSeconds(86400).toString());
          }
        } else {
          later(k % 13 == 0 ? 7 * 1440 : 80 + (k * 17) % 1350);
          act("tech", asset, "assign", "custodian", person);
          later(2);
          act("tech", req, "link", "target", asset, "relation", "related");
          for (Object row :
              db.rows(
                  "select id,record,team,title,requires_asset from tasks where record=? order by"
                      + " id",
                  req)) {
            var task = (JSONObject) row;
            user(task.getString("team").equals("Facilities") ? "facilities" : "tech");
            later(10 + k % 51);
            task.put("status", "Done")
                .put("evidence", task.getString("title") + " completed at " + SITES[site] + ".");
            if (task.getBoolean("requires_asset")) task.put("asset", asset);
            Catalog.finishTask(db, task);
          }
          later(7);
          act(
              "tech",
              req,
              "fulfill",
              "resolution",
              onboarding
                  ? "Account activated and badge ready at reception."
                  : ship
                      ? "Delivery confirmed by the receiving team."
                      : "Device checked out at the service desk.");
          confirm(person, req, k);
        }
      }
    }
    // Every employee has equipment. The configuration-only administrator cannot submit tickets.
    String requester = person.equals("admin") ? "alex" : person;
    String device = devices.get(requester);
    LocalDate ready = base.plusDays(1);
    if (request && !pending && !returned && !cancelled) {
      ready = db.now.atZone(CENTRAL).toLocalDate().plusDays(1);
    }
    LocalDate latest = first.plusMonths(m).atEndOfMonth();
    if (m == 2) latest = through.minusDays(1);
    int span = (int) Math.max(0, latest.toEpochDay() - ready.toEpochDay());
    LocalDate visit = ready.plusDays(Math.min(span, k % 6));
    if (visit.getDayOfWeek().getValue() > 5 && visit.plusDays(2).isBefore(latest))
      visit = visit.plusDays(8 - visit.getDayOfWeek().getValue());
    db.now = at(visit, 8 + k % 6, k % 47);
    incident(requester, device, k, ISSUES[examples.nextInt(ISSUES.length)], false, "closed");
  }

  private record Issue(
      String service, String category, String symptom, String detail, String repair) {}

  private static final Issue[] ISSUES = {
    new Issue(
        "Workplace",
        "Display",
        "Dock loses second display",
        "The second monitor goes blank after waking the laptop.",
        "Updated the dock profile and verified both displays after sleep."),
    new Issue(
        "Applications",
        "Documents",
        "Document preview is blank",
        "Documents open in a new window but the preview pane stays empty.",
        "Rebuilt the preview cache and confirmed the document opens normally."),
    new Issue(
        "Network",
        "Connectivity",
        "Wireless connection drops",
        "The connection resets when moving between meeting rooms.",
        "Refreshed the wireless profile and verified roaming."),
    new Issue(
        "Workplace",
        "Printing",
        "Receipt printer pauses between jobs",
        "The workstation shows the printer as paused after every job.",
        "Cleared the stale queue and printed a test receipt."),
    new Issue(
        "Applications",
        "Reporting",
        "Daily activity report times out",
        "The daily report stops before the last page loads.",
        "Rebuilt the report index and verified all pages load."),
    new Issue(
        "Workplace",
        "Audio",
        "Headset microphone unavailable",
        "The meeting app sees the headset but receives no sound.",
        "Selected the correct input and confirmed a test call."),
    new Issue(
        "Network",
        "Remote access",
        "Remote session disconnects",
        "The remote workspace disconnects after a few minutes.",
        "Refreshed the connection profile and watched a full session."),
    new Issue(
        "Applications",
        "Messaging",
        "Shared calendar stops updating",
        "New meeting times only appear after a manual refresh.",
        "Rebuilt the calendar subscription and confirmed automatic updates."),
    new Issue(
        "Workplace",
        "Scanning",
        "Scanner feeds two pages at once",
        "The document feed misses every second page in a batch.",
        "Replaced the feed roller and rescanned a test document."),
    new Issue(
        "Applications",
        "Access",
        "Staff portal repeats sign-in",
        "The home page sends the user back to the sign-in page.",
        "Cleared the expired session and verified access from the workstation."),
    new Issue(
        "Network",
        "Voice",
        "Calls have intermittent audio",
        "Staff hear gaps in audio on calls between offices.",
        "Moved voice traffic to the backup path and tested audio quality."),
    new Issue(
        "Applications",
        "Workflow",
        "Approval queue shows stale items",
        "Completed work is still listed as pending after a refresh.",
        "Restarted the queue synchronizer and reconciled the pending items.")
  };
  private static final Issue LINK =
      new Issue(
          "Network",
          "Connectivity",
          "Branch connection interrupted",
          "Multiple workstations lost connectivity during a circuit handoff.",
          "Moved the site to the secondary link and confirmed connectivity.");
  private static final Issue SYNC =
      new Issue(
          "Applications",
          "Synchronization",
          "Branch records slow to refresh",
          "Several users see delayed updates after saving forms.",
          "Restarted the synchronization worker and checked the latest entries.");

  private String incident(
      String who, String asset, int k, Issue issue, boolean major, String status)
      throws SQLException {
    boolean high = major || k % 8 == 0 || issue == LINK || issue == SYNC;
    var input =
        obj(
            "kind",
            "INC",
            "title",
            issue.symptom() + " · " + SITES[site],
            "description",
            issue.detail(),
            "service",
            issue.service(),
            "category",
            issue.category(),
            "impact",
            high ? "High" : k % 5 == 1 ? "Low" : "Medium",
            "urgency",
            major ? "High" : k % 7 == 0 && !high ? "Low" : "Medium",
            "started",
            db.now.minusSeconds(60L * (2 + k % 25)).toString());
    boolean personal = asset.equals(devices.get(who));
    if (personal) input.put("asset", asset);
    String id = create(who, input);
    if (status.equals("new")) return id;
    String owner = major ? "tech" : AGENTS[(k / 11) % AGENTS.length];
    if (owner.equals(who)) owner = owner.equals("tech") ? "lead" : "tech";
    later(2 + k % 7);
    if (!personal) act(owner, id, "link", "target", asset, "relation", "affects");
    if (status.equals("cancel") || personal && status.equals("closed") && k % 41 == 15) {
      act(who, id, "cancel", "reason", "The issue was already reported by a colleague.");
      return id;
    }
    act(owner, id, "claim");
    if (status.equals("assigned")) return id;
    later(2);
    act(owner, id, "start");
    later(major ? 2 : 5 + k % (high ? 24 : 73));
    if (k % 4 == 0)
      act(
          owner,
          id,
          "note",
          "text",
          "Checked the device history and reproduced the symptoms at " + SITES[site] + ".");
    act(
        owner,
        id,
        "reply",
        "text",
        "We are investigating the "
            + issue.category().toLowerCase(Locale.ROOT)
            + " issue at "
            + SITES[site]
            + ".");
    if (major) {
      act(
          owner,
          id,
          "major",
          "lead",
          "lead",
          "communications",
          owner,
          "deadline",
          db.now.plusSeconds(1800).toString());
      later(4);
      act(
          owner,
          id,
          "draftUpdate",
          "text",
          "The team has isolated the disruption and is restoring normal service.");
      later(3);
      act("lead", id, "approveUpdate");
    }
    if (status.equals("progress")) return id;
    if (status.equals("hold") || personal && k % 17 == 3 && status.equals("closed")) {
      later(7);
      act(
          owner,
          id,
          "hold",
          "reason",
          "Waiting for the requester to confirm the affected workstation.",
          "requesterWait",
          true,
          "nextReview",
          db.now.plusSeconds(86400).toString());
      if (status.equals("hold")) return id;
      later(47);
      act(who, id, "reply", "text", "Confirmed. This is the workstation listed on the ticket.");
      if (Desk.get(db, id, false).getString("state").equals("On hold")) act(owner, id, "resume");
    }
    int delay = major ? 96 + k % 155 : 24 + (k * 23) % 187;
    if (personal && status.equals("closed") && k % 24 == 0) delay = 580;
    later(delay);
    var info = obj("code", "Fixed", "resolution", issue.repair());
    if (major)
      info.put("actionOwner", "lead")
          .put("due", db.now.plusSeconds(7 * 86400).toString())
          .put(
              "review", "Check the failover drill and document lessons with the site coordinator.");
    act(
        owner,
        id,
        "resolve",
        "code",
        info.getString("code"),
        "resolution",
        info.getString("resolution"),
        "actionOwner",
        info.opt("actionOwner"),
        "due",
        info.opt("due"),
        "review",
        info.opt("review"));
    if (status.equals("resolved")) return id;
    if (personal && k % 31 == 7) {
      later(15);
      act(who, id, "reopen", "reason", "The symptom returned after a restart.");
      later(53);
      act(
          owner,
          id,
          "resolve",
          "code",
          "Fixed",
          "resolution",
          "Applied the correction to the startup configuration and repeated the test.");
    }
    confirm(who, id, k);
    return id;
  }

  private final List<String> gateways = new ArrayList<>();

  private void branch() throws SQLException {
    int m = site % 3;
    Issue fault = site % 2 == 0 ? LINK : SYNC;
    LocalDate start = day(m, site * 7 + 2, 12);
    db.now = at(start, 7, 0);
    String service = fault.service();
    String machine =
        inventory(
            fault == LINK ? "Router" : "Server",
            fault == LINK ? "Edge gateway 600" : "Branch server 420",
            service,
            fault == LINK ? 2300 : 4200,
            0);
    gateways.add(machine);
    act("tech", machine, "assign", "custodian", "lead");
    db.now = at(start, 9, site);
    int key = 1500 + site * 2;
    String a = incident(staff.get(site).get(6), machine, key, fault, site % 7 == 0, "closed");
    db.now = at(start.plusDays(1), 10, site);
    String b = incident(staff.get(site).get(7), machine, key + 1, fault, false, "closed");
    db.now = at(start.plusDays(2), 9, site);
    String problem =
        create(
            "lead",
            obj(
                "kind",
                "PRB",
                "team",
                "IT",
                "service",
                service,
                "title",
                (fault == LINK
                        ? "Recurring circuit handoff failures"
                        : "Recurring synchronization delay")
                    + " · "
                    + SITES[site],
                "impact",
                "Repeated interruption to front office work.",
                "description",
                fault.detail()));
    act("lead", problem, "link", "target", a, "relation", "related");
    act("lead", problem, "link", "target", b, "relation", "related");
    act("lead", problem, "link", "target", machine, "relation", "affects");
    later(45);
    act("lead", problem, "triage");
    later(90);
    act("lead", problem, "investigate");
    later(140);
    act("lead", problem, "knownError", "workaround", fault.repair());
    String fix =
        fault == LINK ? "Update gateway failover timing" : "Update synchronization retry interval";
    later(20 * 60);
    act(
        "lead",
        problem,
        "plan",
        "root",
        fault == LINK
            ? "Standby circuit starts too late after a failed handoff."
            : "Retries overlap while the previous batch is running.",
        "corrective",
        fix,
        "due",
        db.now.plusSeconds(9 * 86400).toString());
    int outcome = site % 9 == 7 ? 1 : 0;
    String change =
        change(machine, service, fix, "Normal", at(start.plusDays(4), 10, site), site, outcome);
    if (outcome == 0) {
      later(600);
      act("lead", problem, "verify", "change", change);
      if (site % 10 != 8) {
        later(1440);
        act(
            "lead",
            problem,
            "resolve",
            "evidence",
            "No repeated failures during two consecutive business cycles.");
        if (site % 13 != 6) {
          later(110);
          act("lead", problem, "close");
        }
      }
    } else {
      later(70);
      act("lead", problem, "link", "target", change, "relation", "related");
    }

    int next = (m + 1) % 3;
    LocalDate maintenance = day(next, site * 5 + 1, 5);
    db.now = at(maintenance, 7, 0);
    String fileServer = inventory("Server", "Office file server 320", "Applications", 3400, 0);
    act("tech", fileServer, "assign", "custodian", "tech");
    change(
        fileServer,
        "Applications",
        "Apply monthly server maintenance",
        "Standard",
        at(maintenance.plusDays(1), 10, site),
        site,
        site % 17 == 9 ? 1 : 0);
    if (site % 5 == 0)
      change(
          fileServer,
          "Applications",
          "Restore document processing capacity",
          "Emergency",
          at(maintenance.plusDays(3), 8, site),
          site,
          0);

    db.now = at(day((m + 2) % 3, site + 3, 5), 10, 0);
    String spare = inventory("Loaner", "Travel laptop 13", "Workplace", 980, 0);
    if (site % 5 != 0) {
      later(120);
      act(
          "tech",
          spare,
          "assign",
          "custodian",
          staff.get(site).get(8),
          "returnDue",
          db.now.atZone(CENTRAL).toLocalDate().plusDays(7).toString());
      if (site % 5 != 1) {
        later(2 * 1440);
        act("tech", spare, "returnAsset");
        switch (site % 5) {
          case 2 -> act("tech", spare, "repair");
          case 3 -> act("tech", spare, "stock");
          case 4 -> {
            act("tech", spare, "retire");
            later(105);
            act(
                "lead",
                spare,
                "dispose",
                "evidence",
                "Storage removal verified against training custody log " + spare);
          }
        }
      }
    }
    if (site < 25) {
      db.now = at(day(m, site + 9, 3), 10, 0);
      String license =
          inventory("Subscription", "Document suite · 12 seats", "Applications", 1440, 12);
      for (int i = 0; i < 5 + site % 8; i++) {
        later(6);
        act("tech", license, "allocate", "holder", staff.get(site).get(i));
      }
    }
  }

  // Outcomes include normal completion, rollback and open changes in four review states.
  private String change(
      String asset,
      String service,
      String title,
      String type,
      Instant submitted,
      int k,
      int outcome)
      throws SQLException {
    db.now = submitted;
    boolean standard = type.equals("Standard"), emergency = type.equals("Emergency");
    boolean high = !standard && (emergency || k % 4 == 0);
    Instant start =
        outcome >= 2
            ? cutoff.plusSeconds((2L + k) * 86400)
            : submitted.plusSeconds(emergency ? 3600 : 32 * 3600);
    var input =
        obj(
            "kind",
            "CHG",
            "team",
            "IT",
            "service",
            service,
            "title",
            title + " · " + SITES[site],
            "asset",
            asset,
            "type",
            type,
            "risk",
            standard ? "Low" : high ? "High" : "Medium",
            "impact",
            "Up to five minutes of interruption at " + SITES[site],
            "implementer",
            "tech",
            "validator",
            "reviewer",
            "start",
            start.toString(),
            "end",
            start.plusSeconds(3600).toString(),
            "test",
            "Staging checks passed with a representative workload.",
            "steps",
            "Save the current configuration. " + title + ". Verify the site connection.",
            "rollback",
            "Restore the prior configuration and repeat the availability checks.",
            "success",
            "All health checks pass for 15 minutes.");
    if (standard) input.put("template", "patch");
    if (emergency)
      input.put(
          "justification",
          "A processing backlog is preventing the branch from completing the daily"
              + " reconciliation.");
    String id = create("tech", input);
    if (outcome == 2) return id;
    later(12);
    act("tech", id, "assess");
    if (outcome == 3) return id;
    later(9);
    act("tech", id, "route");
    if (outcome == 4) return id;
    if (!standard) {
      later(13);
      vote(
          id,
          "lead",
          "Approve",
          emergency ? "Emergency window confirmed." : "Reviewed service impact and fallback plan.");
      if (high && !emergency) {
        later(13);
        vote(id, "reviewer", "Approve", "Independent staging results reviewed.");
      }
    }
    later(7);
    act("tech", id, "schedule");
    if (outcome >= 5) return id;
    db.now = start;
    act("tech", id, "implement");
    later(23);
    if (outcome == 1) {
      act("tech", id, "fail", "reason", "Response time exceeded the agreed limit.");
      later(12);
      act(
          "tech",
          id,
          "rollback",
          "evidence",
          "Restored prior configuration. The readiness check passed.");
    } else {
      act("tech", id, "test", "evidence", "Deployment completed and all endpoints responded.");
      later(18);
      act(
          "reviewer",
          id,
          "validate",
          "evidence",
          "Independent site checks stayed within target for 15 minutes.");
    }
    later(72);
    act(
        "lead",
        id,
        "close",
        "review",
        outcome == 1
            ? "Rollback verified. Revise the performance test before resubmitting."
            : "Service stable. Reviewed the change log with the support lead.");
    return id;
  }

  private void extras() throws SQLException {
    for (int i = 0; i < 60; i++) {
      site = i % 35;
      String who = staff.get(site).get(5 + i % 6);
      String status = "closed";
      if (i < 30) {
        db.now = at(day(i % 3, i * 5, 4), 9, i);
      } else {
        status =
            switch (i % 6) {
              case 0 -> "new";
              case 1 -> "assigned";
              case 2, 3 -> "progress";
              case 4 -> "hold";
              default -> "resolved";
            };
        db.now =
            status.equals("resolved")
                ? cutoff.minusSeconds(27 * 3600L)
                : cutoff.minusSeconds(60L * (150 + i * 2 + (i % 6 == 2 ? 4800 : 0)));
      }
      String asset = devices.get(who);
      if (db.one(
              "select 1 from custody where asset=? and holder=? and assigned<=?",
              asset,
              who,
              db.now)
          == null) {
        // These earlier incidents came from a workstation predating the new inventory.
        asset = gateways.get(site);
        if (db.one("select 1 from work where id=? and created<=?", asset, db.now) == null) {
          db.now = time(Desk.get(db, asset, false).getString("created")).plusSeconds(48 * 3600);
        }
      }
      incident(
          who,
          asset,
          3001 + i,
          asset.equals(gateways.get(site))
              ? (site % 2 == 0 ? LINK : SYNC)
              : ISSUES[(i + 3) % ISSUES.length],
          false,
          status);
    }
    for (site = 0; site < 7; site++)
      change(
          gateways.get(site),
          site % 2 == 0 ? "Network" : "Applications",
          "Expand standby capacity",
          "Normal",
          cutoff.minusSeconds((site + 4L) * 3600),
          site,
          Math.min(5, 2 + site));
    // Account for the last elapsed interval before handing active clocks back to the scheduler.
    db.now = cutoff;
    Catalog.invitations(db);
    for (Object x :
        db.rows(
            "select id from work where external_id like ? and kind in ('INC','REQ') and state not"
                + " in ('Closed','Canceled','Rejected')",
            SERIES + "%")) {
      Desk.tick(db, ((JSONObject) x).getString("id"));
    }
  }
}
