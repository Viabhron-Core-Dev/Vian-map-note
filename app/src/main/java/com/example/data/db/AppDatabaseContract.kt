package com.example.data.db

/**
 * Shared Database Architecture Boundary for Vian Maps local-first modules.
 *
 * All structured user-owned records (Places, Placemarks, Saved Routes, Waypoints)
 * share this single persistent SQLite database alongside cached OSM feature indices,
 * keeping user records cleanly separated from disposable tile caches and upgraded
 * through explicit Room schema migrations.
 */
object AppDatabaseContract {
    const val DATABASE_NAME = "map_app_master.db"
    const val CURRENT_VERSION = 10

    // Active shared tables (v10):
    // - retained_tiles
    // - osm_pois, osm_buildings, osm_regions, osm_roads
    // - routing_graph_tiles
    // - user_places (Shared Place & Placemark records)
    // - saved_routes (Ordered user-created route geometry)
    // - route_waypoints (Ordered waypoints linked to saved_routes / optional user_places)
    // - saved_areas (Persistent offline Area Details snapshots, separate from tile caches)
    // - notes (Standalone Notes workspace notes)
    // - note_checklist_items (Normalized checklist items linked to notes via FK cascade)
    // - habits (Recurring Habits and Finite Tasks)
    // - habit_sub_habits (Ordered Combination sub-habits with ON DELETE RESTRICT FK)
    // - habit_config_revisions (Append-only schedule/target/status snapshots for historical accuracy)
    // - habit_records (Unique-keyed dated Yes/No, Measurable, Sub-habit check-in and daily note records)
    // - task_progress_logs (Append-only dated finite Task quota progress increments)
    // - expense_outings (Expense shopping outings with snapshotted ISO currency and optional soft Map Place ID)
    // - expense_items (Expense line items linked to expense_outings via ON DELETE RESTRICT FK)
    // - mp_areas (Memory Palace Phase 1 Areas with local inch coordinates, independent of GPS)
    // - mp_buildings (Memory Palace Phase 1 Buildings with nullable areaId ON DELETE SET NULL FK)
    // - mp_floors (Memory Palace Phase 1 Floors with nullable buildingId ON DELETE SET NULL FK)
    // - mp_rooms (Memory Palace Phase 1 Rooms with nullable floorId ON DELETE SET NULL FK)
    // - mp_room_blueprints (Memory Palace Phase 2 Room Blueprint dimensions in 1 ft = 12 in grid units)
    // - mp_room_walls (Memory Palace Phase 2 Room Blueprint integer grid walls linked to mp_room_blueprints)
    // - mp_wall_openings (Memory Palace Phase 2 Door & Window openings linked to mp_room_walls via ON DELETE RESTRICT)
    // - mp_room_furniture (Memory Palace Stage 3C placed furniture metadata linked to mp_room_blueprints)
    // - mp_furniture_cells (Memory Palace Stage 3C normalized furniture tile cells with composite FK + unique room cell constraint)
}
