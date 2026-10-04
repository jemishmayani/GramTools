# Frozen schema fixtures

`project-vN.json` is a project file exactly as schema version N wrote it.

- Never edit a fixture after its version has been released.
- When `ProjectJson.CURRENT_SCHEMA_VERSION` is bumped to N, add `project-vN.json`
  (the encoded output of `fullFixtureProject()` at that version) and a migration from N - 1.
