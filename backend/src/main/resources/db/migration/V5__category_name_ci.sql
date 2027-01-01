-- Category names are unique case-insensitively (enforced in Java until now).
CREATE UNIQUE INDEX categories_name_lower_key ON categories (lower(name));
