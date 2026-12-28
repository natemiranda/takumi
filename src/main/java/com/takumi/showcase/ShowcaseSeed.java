package com.takumi.showcase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.takumi.build.BuildMode;
import com.takumi.build.BuildService;
import com.takumi.build.BuildView;
import com.takumi.flow.BuildStep;
import com.takumi.repo.UserRepository;
import com.takumi.domain.User;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Sample showcase content so the page is not empty: the prototype's three sample authors and their
 * published builds, read from {@code showcase-seed.json}. It builds them through the real services, so the
 * sample builds follow the same rules as anyone's. Safe to run again: a post with the same title by the
 * same author is not added twice. The prototype's generated photos are not carried over.
 */
public final class ShowcaseSeed {

    private ShowcaseSeed() {
    }

    public static void apply(UserRepository users, BuildService builds, ShowcaseService showcase, Instant now) {
        JsonNode seed = read();
        for (JsonNode a : seed.get("authors")) {
            UUID id = UUID.fromString(a.get("userId").asText());
            if (users.find(id).isEmpty()) {
                users.save(new User(id, a.get("email").asText(), a.get("displayName").asText(), null,
                        a.get("bio").asText(), null, User.Settings.BLANK));
            }
        }
        List<String> existing = showcase.list().stream().map(v -> v.post().title()).toList();
        int index = 0;
        for (JsonNode p : seed.get("posts")) {
            // The first post is the newest, as in the prototype's list.
            Instant at = now.minusSeconds(index++);
            String title = p.get("title").asText();
            if (existing.contains(title)) {
                continue;
            }
            UUID author = UUID.fromString(p.get("author").asText());
            BuildView build = builds.createBuild(author, BuildMode.FREE);
            for (JsonNode part : p.get("parts")) {
                builds.addPart(author, build.buildId(), UUID.fromString(part.get("partId").asText()), null,
                        part.get("quantity").asInt());
            }
            builds.updateBuild(author, build.buildId(), p.get("buildName").asText(), null);
            builds.setStep(author, build.buildId(), BuildStep.REVIEW);
            showcase.publishAt(author, build.buildId(), title, p.get("description").asText(), List.of(), at);
        }
    }

    private static JsonNode read() {
        try (InputStream in = ShowcaseSeed.class.getResourceAsStream("/showcase-seed.json")) {
            if (in == null) {
                throw new IOException("showcase-seed.json is not on the classpath. Run tools/export_feature_data.py.");
            }
            return new ObjectMapper().readTree(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
