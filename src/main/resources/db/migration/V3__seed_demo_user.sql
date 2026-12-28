-- One account so the demo can sign in: demo@takumi.test, password "takumi-demo" (a PBKDF2 hash is stored,
-- never the password). Change it before showing this to anyone outside the class.
INSERT INTO users (user_id, email, password_hash, display_name, bio)
VALUES ('5a2f6e0c-3b1d-4c7e-9a10-7d3e5f1b9c42', 'demo@takumi.test', 'pbkdf2$120000$SCP0TJrdX0CLdz27v3TWIg==$5xcX7IdhY3LGMkyG7CZigfFy4uOWNbzeFUfRC2qnebQ=', 'Takumi Builder',
        'Hardware Enthusiast & PC Builder');

INSERT INTO user_settings (user_id, experience_level)
VALUES ('5a2f6e0c-3b1d-4c7e-9a10-7d3e5f1b9c42', 'EXPERIENCED');
