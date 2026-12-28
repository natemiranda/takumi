package com.takumi;

import com.fasterxml.jackson.databind.JsonNode;
import com.takumi.domain.Part;
import com.takumi.domain.PartType;
import com.takumi.engine.BuildIssue;
import com.takumi.engine.IssueType;
import com.takumi.engine.OptimizationEngine;
import com.takumi.engine.PartRef;
import com.takumi.engine.Tier;
import com.takumi.flow.BuildStep;
import com.takumi.flow.GuidedFlow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Runs the Java engine and guided flow over 500 builds that were first run through the JavaScript
 * prototype (see tools/export_parity_data.py) and requires identical results: same issues in the
 * same order with the same messages, same tier, same bottleneck flag, same guided-flow state.
 */
public class ParityTest {

    private final OptimizationEngine engine = new OptimizationEngine();
    private final GuidedFlow flow = new GuidedFlow();

    @Test
    public void javaEngineMatchesJavaScriptEngineOnEveryBuild() throws Exception {
        Map<String, Part> catalog = PartLoader.loadParts();
        Map<UUID, String> jsIds = new HashMap<>();
        catalog.forEach((jsId, part) -> jsIds.put(part.partId(), jsId));
        JsonNode builds = PartLoader.readResource("engine-parity.json").get("builds");
        assertEquals(500, builds.size());

        Set<IssueType> seen = EnumSet.noneOf(IssueType.class);
        int index = 0;
        for (JsonNode expected : builds) {
            String where = "build #" + index++ + " " + expected.get("partIds");
            List<Part> parts = PartLoader.resolve(catalog, expected.get("partIds"));

            List<BuildIssue> issues = engine.validate(parts);
            JsonNode expectedIssues = expected.get("issues");
            assertEquals(where + " issue count", expectedIssues.size(), issues.size());
            for (int i = 0; i < issues.size(); i++) {
                BuildIssue actual = issues.get(i);
                JsonNode want = expectedIssues.get(i);
                assertEquals(where + " type", want.get("type").asText(), actual.type().name());
                assertEquals(where + " severity", want.get("severity").asText(), actual.severity().name());
                assertRef(where + " part", want.get("part"), actual.part(), jsIds);
                assertRef(where + " conflictingPart", want.get("conflictingPart"), actual.conflictingPart(), jsIds);
                assertEquals(where + " message", want.get("message").asText(), actual.message());
                seen.add(actual.type());
            }

            Optional<Tier> tier = engine.rateTier(parts);
            JsonNode wantTier = expected.get("tier");
            assertEquals(where + " tier", wantTier.isNull() ? null : wantTier.asText(),
                    tier.map(Tier::name).orElse(null));
            assertEquals(where + " bottleneck", expected.get("hasBottleneck").asBoolean(),
                    engine.detectBottleneck(parts));

            JsonNode wantFlow = expected.get("flow");
            assertEquals(where + " first incomplete step", wantFlow.get("firstIncomplete").asText(),
                    flow.firstIncomplete(parts).name());
            for (BuildStep step : BuildStep.values()) {
                List<String> wantMissing = new ArrayList<>();
                wantFlow.get("missing").get(step.name()).forEach(slug -> wantMissing.add(slug.asText()));
                List<String> actualMissing = flow.missing(step, parts).stream().map(PartType::slug).toList();
                assertEquals(where + " missing for " + step, wantMissing, actualMissing);
            }
        }

        // Guard against a vacuous pass: the exported builds must exercise the rules.
        // MEMORY_MISMATCH is covered by RulesTest, because the catalog is all DDR5 right now.
        Set<IssueType> mustSee = EnumSet.of(IssueType.SOCKET_MISMATCH, IssueType.GPU_TOO_LONG,
                IssueType.COOLER_TOO_TALL, IssueType.POWER_SHORTFALL, IssueType.BOTTLENECK,
                IssueType.FORM_FACTOR_MISMATCH);
        assertTrue("issue types seen in parity data: " + seen, seen.containsAll(mustSee));
    }

    private static void assertRef(String label, JsonNode want, PartRef actual, Map<UUID, String> jsIds) {
        if (want.isNull()) {
            assertEquals(label, null, actual);
            return;
        }
        assertEquals(label + " id", want.get("partId").asText(), jsIds.get(actual.partId()));
        assertEquals(label + " name", want.get("name").asText(), actual.name());
        assertEquals(label + " slug", want.get("categorySlug").asText(), actual.categorySlug());
        assertEquals(label + " slot", want.get("slotLabel").asText(), actual.slotLabel());
    }
}
