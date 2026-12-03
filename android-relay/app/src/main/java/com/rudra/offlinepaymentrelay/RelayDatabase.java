package com.rudra.offlinepaymentrelay;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Durable relay outbox. A GATT success response follows a committed insert. */
final class RelayDatabase extends SQLiteOpenHelper {
    private static final String NAME = "relay-outbox.db";
    private static final int VERSION = 1;

    RelayDatabase(Context context) { super(context, NAME, null, VERSION); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE relay_outbox (" +
            "intent_id TEXT PRIMARY KEY NOT NULL, payload TEXT NOT NULL, " +
            "state TEXT NOT NULL DEFAULT 'PENDING', attempts INTEGER NOT NULL DEFAULT 0, " +
            "last_error TEXT, received_at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX relay_outbox_state_idx ON relay_outbox(state, received_at)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Add a versioned migration here before incrementing VERSION.
    }

    synchronized boolean enqueue(String payload) throws Exception {
        JSONObject json = new JSONObject(payload);
        String id = json.getString("id");
        if (id.trim().isEmpty() || id.length() > 64) {
            throw new IllegalArgumentException("Invalid intent id");
        }

        SQLiteDatabase db = getWritableDatabase();
        try (Cursor cursor = db.query("relay_outbox", new String[]{"payload"},
                "intent_id=?", new String[]{id}, null, null, null)) {
            if (cursor.moveToFirst()) {
                if (!payload.equals(cursor.getString(0))) {
                    throw new IllegalStateException("Intent ID already exists with different payload");
                }
                return false;
            }
        }

        ContentValues values = new ContentValues();
        values.put("intent_id", id);
        values.put("payload", payload);
        values.put("state", "PENDING");
        values.put("received_at", System.currentTimeMillis());
        db.insertOrThrow("relay_outbox", null, values);
        return true;
    }

    synchronized List<OutboxItem> pending(int limit) {
        List<OutboxItem> items = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query("relay_outbox",
                new String[]{"intent_id", "payload", "attempts"},
                "state='PENDING'", null, null, null, "received_at ASC",
                Integer.toString(limit))) {
            while (cursor.moveToNext()) {
                items.add(new OutboxItem(cursor.getString(0), cursor.getString(1),
                    cursor.getInt(2)));
            }
        }
        return items;
    }

    synchronized void delivered(String id) {
        getWritableDatabase().delete("relay_outbox", "intent_id=?", new String[]{id});
    }

    synchronized void retrying(String id, String error) {
        String safeError = error == null ? "Temporary forwarding failure"
            : error.substring(0, Math.min(240, error.length()));
        getWritableDatabase().execSQL(
            "UPDATE relay_outbox SET attempts=attempts+1,last_error=? WHERE intent_id=?",
            new Object[]{safeError, id});
    }

    synchronized void rejected(String id, String error) {
        ContentValues values = new ContentValues();
        values.put("state", "FAILED");
        String safeError = error == null ? "Backend rejected intent" : error;
        values.put("last_error", safeError.substring(0, Math.min(240, safeError.length())));
        getWritableDatabase().update("relay_outbox", values, "intent_id=?",
            new String[]{id});
    }

    synchronized int pendingCount() {
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM relay_outbox WHERE state='PENDING'", null)) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }

    static final class OutboxItem {
        private final String id;
        private final String payload;
        private final int attempts;

        OutboxItem(String id, String payload, int attempts) {
            this.id = id;
            this.payload = payload;
            this.attempts = attempts;
        }

        String id() { return id; }
        String payload() { return payload; }
        int attempts() { return attempts; }
    }
}
