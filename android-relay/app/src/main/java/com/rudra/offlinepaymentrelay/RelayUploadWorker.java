package com.rudra.offlinepaymentrelay;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Retries transient failures using WorkManager's persisted exponential backoff. */
public final class RelayUploadWorker extends Worker {
    public RelayUploadWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @Override public Result doWork() {
        SharedPreferences prefs = getApplicationContext()
            .getSharedPreferences("relay", Context.MODE_PRIVATE);
        String endpoint = prefs.getString("endpoint", "");
        if (endpoint == null || endpoint.trim().isEmpty()) return Result.retry();

        RelayDatabase database = new RelayDatabase(getApplicationContext());
        try {
            for (RelayDatabase.OutboxItem item : database.pending(50)) {
                HttpURLConnection connection = null;
                try {
                    connection = (HttpURLConnection) new URL(endpoint).openConnection();
                    connection.setRequestMethod("POST");
                    connection.setDoOutput(true);
                    connection.setConnectTimeout(10000);
                    connection.setReadTimeout(15000);
                    connection.setRequestProperty("Content-Type", "application/json");
                    connection.setRequestProperty("Accept", "application/json");

                    try (OutputStream output = connection.getOutputStream()) {
                        output.write(item.payload().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }

                    int status = connection.getResponseCode();
                    if (status >= 200 && status < 300) {
                        database.delivered(item.id());
                    } else if (isTransient(status)) {
                        database.retrying(item.id(), "Backend HTTP " + status);
                        return Result.retry();
                    } else if (status >= 400 && status < 500) {
                        database.rejected(item.id(), "Backend HTTP " + status);
                    } else {
                        database.retrying(item.id(), "Unexpected backend HTTP " + status);
                        return Result.retry();
                    }
                } catch (IOException error) {
                    database.retrying(item.id(),
                        error.getClass().getSimpleName() + ": " + error.getMessage());
                    return Result.retry();
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
            return database.pendingCount() == 0 ? Result.success() : Result.retry();
        } finally {
            database.close();
        }
    }

    private boolean isTransient(int status) {
        return status == HttpURLConnection.HTTP_CLIENT_TIMEOUT
            || status == 425
            || status == 429
            || status >= 500;
    }
}
