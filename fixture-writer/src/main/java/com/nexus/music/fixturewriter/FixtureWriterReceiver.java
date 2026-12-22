package com.nexus.music.fixturewriter;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Process;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Test-only writer process with its own package and MediaStore owner identity. */
public final class FixtureWriterReceiver extends BroadcastReceiver {
    public static final String ACTION_CREATE = "com.nexus.music.fixturewriter.CREATE";
    public static final String ACTION_PUBLISH = "com.nexus.music.fixturewriter.PUBLISH";
    public static final String ACTION_DELETE = "com.nexus.music.fixturewriter.DELETE";

    public static final String EXTRA_DISPLAY_NAME = "display_name";
    public static final String EXTRA_PAYLOAD = "payload";
    public static final String EXTRA_URI = "uri";
    public static final String EXTRA_WRITER_PACKAGE = "writer_package";
    public static final String EXTRA_WRITER_UID = "writer_uid";
    public static final String EXTRA_OWNER_PACKAGE = "owner_package";
    public static final String EXTRA_IS_PENDING = "is_pending";
    public static final String EXTRA_COLLECTION_UPDATE_COUNT = "collection_update_count";
    public static final String EXTRA_COLLECTION_UPDATE_ERROR = "collection_update_error";
    public static final String EXTRA_PENDING_AFTER_COLLECTION = "pending_after_collection";
    public static final String EXTRA_ITEM_UPDATE_COUNT = "item_update_count";
    public static final String EXTRA_PENDING_AFTER_ITEM = "pending_after_item";
    public static final String EXTRA_DELETE_COUNT = "delete_count";
    public static final String EXTRA_PAYLOAD_SIZE = "payload_size";
    public static final String EXTRA_READBACK_SIZE = "readback_size";
    public static final String EXTRA_ROW_SIZE = "row_size";
    public static final String EXTRA_PAYLOAD_SHA256 = "payload_sha256";
    public static final String EXTRA_READBACK_SHA256 = "readback_sha256";
    public static final String EXTRA_IS_MUSIC = "is_music";
    public static final String EXTRA_OWNER_AFTER_COLLECTION = "owner_after_collection";
    public static final String EXTRA_IS_MUSIC_AFTER_COLLECTION = "is_music_after_collection";
    public static final String EXTRA_ROW_SIZE_AFTER_COLLECTION = "row_size_after_collection";
    public static final String EXTRA_OWNER_AFTER_ITEM = "owner_after_item";
    public static final String EXTRA_IS_MUSIC_AFTER_ITEM = "is_music_after_item";
    public static final String EXTRA_ROW_SIZE_AFTER_ITEM = "row_size_after_item";
    public static final String EXTRA_ERROR = "error";

    private static final String AUDIO_COLLECTION = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI.toString();

    @Override
    public void onReceive(Context context, Intent intent) {
        final PendingResult result = goAsync();
        final Intent request = new Intent(intent);
        new Thread(() -> handleRequest(context.getApplicationContext(), request, result),
                "fixture-writer-request").start();
    }

    private void handleRequest(Context context, Intent request, PendingResult result) {
        Bundle response = new Bundle();
        response.putString(EXTRA_WRITER_PACKAGE, context.getPackageName());
        response.putInt(EXTRA_WRITER_UID, Process.myUid());
        boolean success = false;
        try {
            String action = request.getAction();
            if (ACTION_CREATE.equals(action)) {
                createFixture(context, request, response);
            } else if (ACTION_PUBLISH.equals(action)) {
                publishFixture(context, request, response);
            } else if (ACTION_DELETE.equals(action)) {
                deleteFixture(context, request, response);
            } else {
                throw new IllegalArgumentException("Unsupported fixture action: " + action);
            }
            success = true;
        } catch (Exception error) {
            response.putString(EXTRA_ERROR, error.getClass().getSimpleName() + ": " + error.getMessage());
        } finally {
            result.setResultCode(success ? Activity.RESULT_OK : Activity.RESULT_CANCELED);
            result.setResultData(response.getString(EXTRA_URI));
            result.setResultExtras(response);
            result.finish();
        }
    }

    private void createFixture(Context context, Intent request, Bundle response) throws Exception {
        String displayName = request.getStringExtra(EXTRA_DISPLAY_NAME);
        if (displayName == null || !displayName.matches("[A-Za-z0-9._-]+\\.wav")) {
            throw new IllegalArgumentException("Invalid fixture display name");
        }
        byte[] payload = request.getByteArrayExtra(EXTRA_PAYLOAD);
        if (payload == null || payload.length == 0) {
            throw new IllegalArgumentException("Fixture payload is empty");
        }

        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_MUSIC + "/CueSmoke/");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri uri = context.getContentResolver().insert(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            throw new IOException("MediaStore insert returned null URI");
        }
        // Keep the provider's actual URI in the result even if a later stage fails.
        response.putString(EXTRA_URI, uri.toString());
        response.putString(EXTRA_DISPLAY_NAME, displayName);
        response.putString(EXTRA_PAYLOAD_SHA256, sha256(payload));
        response.putInt(EXTRA_PAYLOAD_SIZE, payload.length);

        try (OutputStream output = context.getContentResolver().openOutputStream(uri, "w")) {
            if (output == null) {
                throw new IOException("MediaStore returned a null output stream for " + uri);
            }
            output.write(payload);
            output.flush();
        }

        byte[] readback;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) {
                throw new IOException("MediaStore returned a null input stream for " + uri);
            }
            readback = readFully(input);
        }
        response.putInt(EXTRA_READBACK_SIZE, readback.length);
        response.putString(EXTRA_READBACK_SHA256, sha256(readback));
        putRowState(context, uri, response);
    }

    private void publishFixture(Context context, Intent request, Bundle response) throws Exception {
        Uri uri = requireFixtureUri(context, request, response);
        long id = ContentUris.parseId(uri);
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.IS_PENDING, 0);
        // First record the original collection-update path, constrained to the exact
        // _id returned by insert(); do not assume whether this route matches pending rows.
        int collectionUpdated = -1;
        try {
            collectionUpdated = context.getContentResolver().update(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    values,
                    MediaStore.Audio.Media._ID + " = ?",
                    new String[]{Long.toString(id)});
        } catch (Exception error) {
            response.putString(EXTRA_COLLECTION_UPDATE_ERROR,
                    error.getClass().getSimpleName() + ": " + error.getMessage());
        }
        response.putInt(EXTRA_COLLECTION_UPDATE_COUNT, collectionUpdated);
        putRowState(context, uri, response);
        response.putInt(EXTRA_PENDING_AFTER_COLLECTION,
                response.getInt(EXTRA_IS_PENDING, -1));
        response.putString(EXTRA_OWNER_AFTER_COLLECTION,
                response.getString(EXTRA_OWNER_PACKAGE));
        response.putInt(EXTRA_IS_MUSIC_AFTER_COLLECTION,
                response.getInt(EXTRA_IS_MUSIC, -1));
        response.putLong(EXTRA_ROW_SIZE_AFTER_COLLECTION,
                response.getLong(EXTRA_ROW_SIZE, -1L));

        // Then exercise the item-URI route independently and report its own count/state.
        int itemUpdated = context.getContentResolver().update(uri, values, null, null);
        response.putInt(EXTRA_ITEM_UPDATE_COUNT, itemUpdated);
        putRowState(context, uri, response);
        response.putInt(EXTRA_PENDING_AFTER_ITEM,
                response.getInt(EXTRA_IS_PENDING, -1));
        response.putString(EXTRA_OWNER_AFTER_ITEM,
                response.getString(EXTRA_OWNER_PACKAGE));
        response.putInt(EXTRA_IS_MUSIC_AFTER_ITEM,
                response.getInt(EXTRA_IS_MUSIC, -1));
        response.putLong(EXTRA_ROW_SIZE_AFTER_ITEM,
                response.getLong(EXTRA_ROW_SIZE, -1L));
    }

    private void deleteFixture(Context context, Intent request, Bundle response) throws Exception {
        Uri uri = requireFixtureUri(context, request, response);
        int deleted = context.getContentResolver().delete(uri, null, null);
        response.putInt(EXTRA_DELETE_COUNT, deleted);
        response.putString(EXTRA_URI, uri.toString());
    }

    private Uri requireFixtureUri(Context context, Intent request, Bundle response) throws IOException {
        String rawUri = request.getStringExtra(EXTRA_URI);
        if (rawUri == null) {
            throw new IllegalArgumentException("Missing fixture URI");
        }
        Uri uri = Uri.parse(rawUri);
        long id = ContentUris.parseId(uri);
        Uri expectedItemUri = ContentUris.withAppendedId(Uri.parse(AUDIO_COLLECTION), id);
        if (!expectedItemUri.equals(uri)) {
            throw new IllegalArgumentException("URI is not a canonical item in the external audio collection: " + uri);
        }
        try (Cursor cursor = context.getContentResolver().query(
                uri,
                new String[]{MediaStore.MediaColumns.OWNER_PACKAGE_NAME},
                null,
                null,
                null)) {
            if (cursor == null || cursor.getCount() != 1 || !cursor.moveToFirst()) {
                throw new IOException("Writer cannot resolve exactly one fixture row: " + uri);
            }
            String ownerPackage = cursor.getString(cursor.getColumnIndexOrThrow(
                    MediaStore.MediaColumns.OWNER_PACKAGE_NAME));
            if (!context.getPackageName().equals(ownerPackage)) {
                throw new SecurityException("Refusing to mutate a MediaStore row not owned by the fixture writer: " + uri);
            }
            response.putString(EXTRA_OWNER_PACKAGE, ownerPackage);
        }
        response.putString(EXTRA_URI, uri.toString());
        return uri;
    }

    private void putRowState(Context context, Uri uri, Bundle response) throws IOException {
        String[] projection = {
                MediaStore.Audio.Media._ID,
                MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
                MediaStore.MediaColumns.IS_PENDING,
                MediaStore.MediaColumns.SIZE,
                MediaStore.Audio.Media.IS_MUSIC
        };
        try (Cursor cursor = context.getContentResolver().query(uri, projection, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) {
                throw new IOException("Writer cannot query its fixture row: " + uri);
            }
            response.putString(EXTRA_OWNER_PACKAGE,
                    cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.OWNER_PACKAGE_NAME)));
            response.putInt(EXTRA_IS_PENDING,
                    cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_PENDING)));
            response.putLong(EXTRA_ROW_SIZE,
                    cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)));
            int isMusicColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.IS_MUSIC);
            response.putInt(EXTRA_IS_MUSIC,
                    cursor.isNull(isMusicColumn) ? -1 : cursor.getInt(isMusicColumn));
        }
    }

    private byte[] readFully(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) != -1) {
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private String sha256(byte[] value) throws NoSuchAlgorithmException {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(value);
        StringBuilder result = new StringBuilder(digest.length * 2);
        for (byte item : digest) {
            result.append(String.format(java.util.Locale.ROOT, "%02x", item & 0xff));
        }
        return result.toString();
    }
}
