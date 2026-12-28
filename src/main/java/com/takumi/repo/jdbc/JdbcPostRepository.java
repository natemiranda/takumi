package com.takumi.repo.jdbc;

import com.takumi.repo.PostRepository;
import com.takumi.showcase.Post;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.takumi.repo.jdbc.JdbcSession.instant;
import static com.takumi.repo.jdbc.JdbcSession.uuid;

public final class JdbcPostRepository implements PostRepository {

    private final JdbcSession session;

    public JdbcPostRepository(JdbcSession session) {
        this.session = session;
    }

    @Override
    public Optional<Post> find(UUID postId) {
        return session.query(Sql.FIND_POST, this::toPost, postId).stream().findFirst();
    }

    @Override
    public Optional<Post> findByBuild(UUID buildId) {
        return session.query(Sql.FIND_POST_BY_BUILD, this::toPost, buildId).stream().findFirst();
    }

    @Override
    public List<Post> findAll() {
        return session.query(Sql.ALL_POSTS, this::toPost);
    }

    @Override
    public void save(Post post) {
        session.inTransaction(() -> {
            session.update(Sql.INSERT_POST, post.postId(), post.userId(), post.buildId(), post.title(),
                    post.description(), post.createdAt());
            int order = 0;
            for (String url : post.photos()) {
                session.update(Sql.INSERT_POST_PHOTO, UUID.randomUUID(), post.postId(), url, order++);
            }
            return null;
        });
    }

    private Post toPost(ResultSet rs) throws SQLException {
        UUID id = uuid(rs, "post_id");
        List<String> photos = session.query(Sql.FIND_POST_PHOTOS, r -> r.getString("url"), id);
        return new Post(id, uuid(rs, "user_id"), uuid(rs, "build_id"), rs.getString("title"),
                rs.getString("description"), instant(rs, "created_at"), photos);
    }
}
