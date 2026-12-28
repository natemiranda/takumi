package com.takumi.repo.jdbc;

import com.takumi.build.Build;
import com.takumi.build.BuildMode;
import com.takumi.build.BuildPart;
import com.takumi.build.BuildStatus;
import com.takumi.domain.PartType;
import com.takumi.engine.BuildIssue;
import com.takumi.engine.IssueType;
import com.takumi.engine.PartRef;
import com.takumi.engine.Severity;
import com.takumi.engine.Tier;
import com.takumi.flow.BuildStep;
import com.takumi.repo.BuildRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.takumi.repo.jdbc.JdbcSession.instant;
import static com.takumi.repo.jdbc.JdbcSession.uuid;

/** Stores builds in builds, build_parts and build_issues. Saving replaces the parts and issues. */
public final class JdbcBuildRepository implements BuildRepository {

    private final JdbcSession session;

    public JdbcBuildRepository(JdbcSession session) {
        this.session = session;
    }

    @Override
    public Optional<Build> find(UUID buildId) {
        return session.query(Sql.FIND_BUILD, this::toBuild, buildId).stream().findFirst();
    }

    @Override
    public List<Build> findByUser(UUID userId) {
        return session.query(Sql.FIND_BUILDS_BY_USER, this::toBuild, userId);
    }

    @Override
    public void save(Build build) {
        session.inTransaction(() -> {
            session.update(Sql.UPSERT_BUILD, build.buildId(), build.userId(), build.name(), build.status(),
                    build.mode(), build.currentStep().ordinal(), build.totalPrice(), build.tier(),
                    build.hasBottleneck(), build.updatedAt());
            session.update(Sql.DELETE_BUILD_PARTS, build.buildId());
            session.update(Sql.DELETE_BUILD_ISSUES, build.buildId());
            int position = 0;
            for (BuildPart bp : build.parts()) {
                session.update(Sql.INSERT_BUILD_PART, bp.buildPartId(), build.buildId(), bp.partId(), bp.listingId(),
                        bp.quantity(), bp.slotLabel(), position++);
            }
            position = 0;
            for (BuildIssue issue : build.issues()) {
                if (issue.part() == null) {
                    continue; // the table needs a part. Engine issues always have one.
                }
                session.update(Sql.INSERT_BUILD_ISSUE, UUID.randomUUID(), build.buildId(), issue.part().partId(),
                        issue.conflictingPart() == null ? null : issue.conflictingPart().partId(), issue.type(),
                        issue.severity(), issue.message(), position++);
            }
            return null;
        });
    }

    @Override
    public void reassign(UUID from, UUID to) {
        session.update(Sql.REASSIGN_BUILDS, to, from);
    }

    @Override
    public void delete(UUID buildId) {
        session.update(Sql.DELETE_BUILD, buildId); // build_parts and build_issues go with it (ON DELETE CASCADE)
    }

    private Build toBuild(ResultSet rs) throws SQLException {
        UUID buildId = uuid(rs, "build_id");
        Build build = new Build(buildId, uuid(rs, "user_id"), rs.getString("name"),
                BuildStatus.valueOf(rs.getString("status")), BuildMode.valueOf(rs.getString("mode")),
                BuildStep.values()[rs.getInt("current_step")], instant(rs, "updated_at"));
        session.query(Sql.FIND_BUILD_PARTS, r -> new BuildPart(uuid(r, "build_part_id"), uuid(r, "part_id"),
                uuid(r, "listing_id"), r.getInt("quantity"), r.getString("slot_label")), buildId)
                .forEach(build.parts()::add);
        List<BuildIssue> issues = new ArrayList<>(session.query(Sql.FIND_BUILD_ISSUES, r -> new BuildIssue(
                IssueType.valueOf(r.getString("type")), Severity.valueOf(r.getString("severity")),
                ref(r, "part_id", "part_name", "part_type"), ref(r, "conflicting_part_id", "conflicting_name",
                "conflicting_type"), r.getString("message"), null), buildId));
        String tier = rs.getString("tier");
        build.restoreSnapshot(rs.getBigDecimal("total_price"), tier == null ? null : Tier.valueOf(tier),
                rs.getBoolean("has_bottleneck"), issues);
        return build;
    }

    private static PartRef ref(ResultSet rs, String id, String name, String type) throws SQLException {
        UUID partId = uuid(rs, id);
        if (partId == null) {
            return null;
        }
        PartType partType = PartType.valueOf(rs.getString(type));
        return new PartRef(partId, rs.getString(name), partType.slug(), partType.slotLabel());
    }
}
