package com.rudra.offlinepaymentrelay;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Durable relay inbox/outbox. A GATT success response is sent only after this insert commits. */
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
        // Versioned migrations must be added here before changing VERSION.
    }

    synchronized boolean enqueue(String payload) throws Exception {
        JSONObject json = new JSONObject(payload);
        String id = json.getString("id");
        if (id.isBlank() || id.length() > 64) throw new IllegalArgumentException("Invalid intent id");
        SQLiteDatabase db = getWritableDatabase();
        try (Cursor c = db.query("relay_outbox", new String[]{"payload"}, "intent_id=?",
                new String[]{id}, null, null, null)) {
            if (c.moveToFirst()) {
                if (!payload.equals(c.getString(0))) {
                    throw new IllegalStateException("Intent ID already exists with different payload");
                }
                return false; // exact duplicate is safe and remains queued
            }
        }
        ContentValues values = new ContentValues();
        values.put("intent_id", id);
        values.put("payload", payload);
        values.put("state", "PENDING");
        values.put("received_at", System.currentTimeMillis());
        if (db.insertOrThrow("relay_outbox", null, values) == -1) {
            throw new IllegalStateException("Could not persist relay payload");
        }
        return true;
    }

    synchronized List<OutboxItem> pending(int limit) {
        List<OutboxItem> items = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("relay_outbox",
                new String[]{"intent_id", "payload", "attempts"},
                "state='PENDING'", null, null, null, "received_at ASC", Integer.toString(limit))) {
            while (c.moveToNext()) items.add(new OutboxItem(c.getString(0), c.getString(1), c.getInt(2)));
        }
        return items;
    }

    synchronized void delivered(String id) {
        getWritableDatabase().delete("relay_outbox", "intent_id=?", new String[]{id});
    }

    synchronized void retrying(String id, String error) {
        ContentValues v = new ContentValues();
        v.put("attempts", "attempts + 1");
        v.put("last_error", error == null ? "Temporary forwarding failure" : error.substring(0, Math.min(240, error.length())));
        getWritableDatabase().execSQL("UPDATE relay_outbox SET attempts=attempts+1,last_error=? WHERE intent_id=?",
                new Object[]{v.getAsString("last_error"), id});
    }

    synchronized void rejected(String id, String error) {
        ContentValues v = new ContentValues();
        v.put("state", "FAILED");
        v.put("last_error", error == null ? "Backend rejected intent" : error.substring(0, Math.min(240, error.length())));
        getWritableDatabase().update("relay_outbox", v, "intent_id=?", new String[]{id});
    }

    synchronized int pendingCount() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM relay_outbox WHERE state='PENDING'", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }
}
record OutboxItem(String id, String payload, int attempts) {}
