package com.takumi.repo.jdbc;

import com.takumi.domain.User;
import com.takumi.repo.UserRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;

import static com.takumi.repo.jdbc.JdbcSession.uuid;

public final class JdbcUserRepository implements UserRepository {

    private final JdbcSession session;

    public JdbcUserRepository(JdbcSession session) {
        this.session = session;
    }

    @Override
    public Optional<User> find(UUID userId) {
        return session.query(Sql.FIND_USER, JdbcUserRepository::map, userId).stream().findFirst();
    }

    @Override
    public Optional<User> findByEmail(String email) {
        return session.query(Sql.FIND_USER_BY_EMAIL, JdbcUserRepository::map, email == null ? "" : email.trim())
                .stream().findFirst();
    }

    @Override
    public void save(User user) {
        User.Settings s = user.settings();
        session.inTransaction(() -> {
            session.update(Sql.UPSERT_USER, user.userId(), user.email(), user.displayName(), user.avatarUrl(),
                    user.bio() == null ? "" : user.bio(), user.passwordHash());
            session.update(Sql.UPSERT_USER_SETTINGS, user.userId(), s.experienceLevel(), s.darkMode(), s.textSize(),
                    s.highContrast(), s.reduceMotion());
            return null;
        });
    }

    @Override
    public void delete(UUID userId) {
        session.update(Sql.DELETE_USER, userId);
    }

    private static User map(ResultSet rs) throws SQLException {
        // A user with no settings row reads as the defaults.
        String textSize = rs.getString("text_size");
        User.Settings settings = new User.Settings(rs.getString("experience_level"),
                rs.getObject("dark_mode", Boolean.class), textSize == null ? "NORMAL" : textSize,
                rs.getBoolean("high_contrast"), rs.getBoolean("reduce_motion"));
        return new User(uuid(rs, "user_id"), rs.getString("email"), rs.getString("display_name"),
                rs.getString("avatar_url"), rs.getString("bio"), rs.getString("password_hash"), settings);
    }
}
