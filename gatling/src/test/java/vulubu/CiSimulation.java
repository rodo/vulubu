package vulubu;

import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;

import io.gatling.javaapi.core.*;
import io.gatling.javaapi.http.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Simulation run by the CI on every pull request (.github/workflows/gatling.yml).
 * The target is always given by -DbaseUrl=..., never hard-coded.
 * Scenarios are described in docs/gatling.md.
 */
public class CiSimulation extends Simulation {

    String baseUrl = System.getProperty("baseUrl", "http://localhost:8000");

    // Account of the test_data fixture (server/catalog/fixtures/test_data.json).
    String email = System.getProperty("email", "gatling@example.org");
    String password = System.getProperty("password", "gatling-load-test");

    // Works of the test_data fixture, one per type.
    String[] workIds = {
        "01940000-0000-7000-8000-000000000001",
        "01940000-0000-7000-8000-000000000002",
        "01940000-0000-7000-8000-000000000003",
    };

    // One login before the load: password hashing is slow on purpose, and the
    // read routes are what the p95 objective is about (specifications.md § 7).
    static volatile String accessToken;

    HttpProtocolBuilder httpProtocol = http
        .baseUrl(baseUrl)
        .acceptHeader("application/json")
        .disableFollowRedirect()
        .disableCaching();

    ScenarioBuilder appStart = scenario("App start")
        .exec(
            http("GET /api/v1/health/")
                .get("/api/v1/health/")
                .check(status().is(200), jsonPath("$.status").is("ok"))
        )
        .exec(
            http("GET /api/v1/app/version/")
                .get("/api/v1/app/version/")
                .check(
                    status().is(200),
                    jsonPath("$.latest_build").exists(),
                    jsonPath("$.latest_version").exists()
                )
        );

    ScenarioBuilder browseCatalogue = scenario("Browse catalogue")
        .exec(session -> session.set("token", accessToken))
        .exec(
            http("GET /api/v1/me/")
                .get("/api/v1/me/")
                .header("Authorization", "Bearer #{token}")
                .check(status().is(200), jsonPath("$.pseudo").exists())
        )
        .foreach(java.util.Arrays.asList(workIds), "workId").on(
            exec(
                http("GET /api/v1/works/{id}/")
                    .get("/api/v1/works/#{workId}/")
                    .header("Authorization", "Bearer #{token}")
                    .check(status().is(200), jsonPath("$.details").exists())
            )
        );

    // Each virtual user writes one entry with its own id (the app chooses entry
    // ids), sends it again (idempotent PUT), then pulls its changes, as the
    // sync worker does (specifications.md § 6.3).
    ScenarioBuilder syncEntries = scenario("Sync entries")
        .exec(session -> session
            .set("token", accessToken)
            .set("entryId", java.util.UUID.randomUUID().toString())
            .set("since", java.time.Instant.now().toString()))
        .exec(
            http("PUT /api/v1/entries/{id}/ (create)")
                .put("/api/v1/entries/#{entryId}/")
                .header("Authorization", "Bearer #{token}")
                .header("Content-Type", "application/json")
                .body(StringBody(
                    "{\"work_id\": \"" + workIds[0] + "\", \"status\": \"finished\", \"finished_on\": \"2026-01-01\", "
                    + "\"rating_objective\": 4, \"rating_personal\": 3, \"book_format\": \"paper\", "
                    + "\"tags\": [\"gatling\"]}"))
                .check(status().is(201), jsonPath("$.work.id").is(workIds[0]))
        )
        .exec(
            http("PUT /api/v1/entries/{id}/ (replace)")
                .put("/api/v1/entries/#{entryId}/")
                .header("Authorization", "Bearer #{token}")
                .header("Content-Type", "application/json")
                .body(StringBody(
                    "{\"work_id\": \"" + workIds[0] + "\", \"status\": \"finished\", \"finished_on\": \"2026-01-01\", "
                    + "\"rating_objective\": 5, \"rating_personal\": 3}"))
                .check(status().is(200), jsonPath("$.rating_objective").is("5"))
        )
        .exec(
            http("GET /api/v1/entries/?since=")
                .get("/api/v1/entries/")
                .queryParam("since", "#{since}")
                .header("Authorization", "Bearer #{token}")
                .check(status().is(200), jsonPath("$.cursor").exists())
        );

    // Lot L3: the social reads, where the visibility rule (EXISTS on friendships,
    // decision 34) runs: the feed, the reviews of a work, the user's own page, and
    // the friend request badge the apps poll (SOC-11); lot L4: the
    // community rankings, one per type (aggregates over the shared entries).
    ScenarioBuilder socialReads = scenario("Social reads")
        .exec(session -> session.set("token", accessToken))
        .exec(
            http("GET /api/v1/me/ (pseudo)")
                .get("/api/v1/me/")
                .header("Authorization", "Bearer #{token}")
                .check(status().is(200), jsonPath("$.pseudo").saveAs("pseudo"))
        )
        .exec(
            http("GET /api/v1/feed/")
                .get("/api/v1/feed/")
                .header("Authorization", "Bearer #{token}")
                .check(status().is(200), jsonPath("$.results").exists())
        )
        .exec(
            http("GET /api/v1/works/{id}/entries/")
                .get("/api/v1/works/" + workIds[0] + "/entries/")
                .header("Authorization", "Bearer #{token}")
                .check(status().is(200), jsonPath("$.results").exists())
        )
        .exec(
            http("GET /api/v1/users/{pseudo}/")
                .get("/api/v1/users/#{pseudo}/")
                .header("Authorization", "Bearer #{token}")
                .check(status().is(200), jsonPath("$.is_me").is("true"))
        )
        .exec(
            http("GET /api/v1/me/friend-requests/count/")
                .get("/api/v1/me/friend-requests/count/")
                .header("Authorization", "Bearer #{token}")
                .check(status().is(200), jsonPath("$.pending").exists())
        )
        .exec(
            http("GET /api/v1/rankings/?type=book")
                .get("/api/v1/rankings/?type=book&period=year&by=objective")
                .header("Authorization", "Bearer #{token}")
                .check(status().is(200), jsonPath("$").exists())
        )
        .exec(
            http("GET /api/v1/rankings/?type=film")
                .get("/api/v1/rankings/?type=film&period=all&by=count")
                .header("Authorization", "Bearer #{token}")
                .check(status().is(200), jsonPath("$").exists())
        )
        .exec(
            http("GET /api/v1/rankings/?type=series")
                .get("/api/v1/rankings/?type=series&period=month&by=personal")
                .header("Authorization", "Bearer #{token}")
                .check(status().is(200), jsonPath("$").exists())
        );

    @Override
    public void before() {
        String body = "{\"email\": \"" + email + "\", \"password\": \"" + password + "\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/auth/token/"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
        try {
            HttpResponse<String> response = HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString());
            Matcher matcher = Pattern.compile("\"access\"\\s*:\\s*\"([^\"]+)\"").matcher(response.body());
            if (response.statusCode() != 200 || !matcher.find()) {
                throw new IllegalStateException(
                    "Login failed (" + response.statusCode() + "): is the test_data fixture loaded?");
            }
            accessToken = matcher.group(1);
        } catch (java.io.IOException | InterruptedException e) {
            throw new IllegalStateException("Login failed: " + e, e);
        }
    }

    {
        setUp(
            appStart.injectOpen(rampUsers(100).during(10)),
            browseCatalogue.injectOpen(rampUsers(100).during(10)),
            // Writes are much rarer than reads.
            syncEntries.injectOpen(rampUsers(30).during(10)),
            socialReads.injectOpen(rampUsers(20).during(10))
        ).protocols(httpProtocol)
         .slos(
             slo.requests().errorRatio().is(0),
             slo.requests().responseTime().percentile(95).lt(300)
         );
    }
}
