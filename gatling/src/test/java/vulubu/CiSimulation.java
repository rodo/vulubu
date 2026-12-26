package vulubu;

import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;

import io.gatling.javaapi.core.*;
import io.gatling.javaapi.http.*;

/**
 * Simulation run by the CI on every pull request (.github/workflows/gatling.yml).
 * The target is always given by -DbaseUrl=..., never hard-coded.
 * Scenarios are described in docs/gatling.md.
 */
public class CiSimulation extends Simulation {

    String baseUrl = System.getProperty("baseUrl", "http://localhost:8000");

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

    {
        setUp(
            appStart.injectOpen(rampUsers(100).during(10))
        ).protocols(httpProtocol)
         .slos(
             slo.requests().errorRatio().is(0),
             slo.requests().responseTime().percentile(95).lt(300)
         );
    }
}
