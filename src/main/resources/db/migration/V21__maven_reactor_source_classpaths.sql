ALTER TABLE maven_module_classpaths ADD COLUMN reactor_modules jsonb NOT NULL DEFAULT '[]'::jsonb;
