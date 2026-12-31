-- When a refresh token was replaced by a new one. NULL if it was not, or if the user logged out.
ALTER TABLE refresh_token ADD COLUMN rotated_at DATETIME(6) NULL;
