package io.freemytv;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import javax.net.ssl.HttpsURLConnection;

/**
 * A random landscape photo from Unsplash, added to My Photos: the home screen and the screensaver show it like any
 * photo, and it stays on the TV's disk, so it shows offline. Unsplash's API guidelines: the access key is the person's
 * own (Secrets, sent with tools/send_key.py, never in the APK), each download is reported to the photo's
 * download_location, and the photographer is credited (CREDIT, in the app's files). Only api.unsplash.com (the API)
 * and images.unsplash.com (the pictures) are reached: https to public addresses, with NetPicture's checks; a key is
 * never logged or put in an error message.
 */
final class UnsplashPhotos {
    private UnsplashPhotos() {}

    static final String API_HOST = "api.unsplash.com", IMAGE_HOST = "images.unsplash.com";
    private static final String RANDOM = "https://" + API_HOST + "/photos/random?orientation=landscape";
    /** The picture at the screensaver's width and no bigger (Unsplash resizes it on its side). */
    private static final String SIZE = "&w=" + Photos.W + "&fit=max&auto=format";
    private static final int JSON_MAX = 64 << 10, CONNECT_MS = 6000, READ_MS = 8000;
    /** The name a photo gets in the private inbox; Photos imports it like any other. */
    private static final String PREFIX = "unsplash-";
    /** The photographer's name and the photo's Unsplash page, two lines. */
    static final String CREDIT = "unsplash-credit.txt";

    /** Whether a key is on the TV (sent with tools/send_key.py). A small file read. */
    static boolean available(Context c) {
        return !Secrets.get(c, Secrets.UNSPLASH_KEY).isEmpty();
    }

    /**
     * Gets one random landscape photo, reports its download to Unsplash, saves the picture in the private inbox and
     * imports it into My Photos. Returns true when a photo was added. Blocking: call it off the UI thread.
     */
    static boolean refresh(Context c) throws IOException {
        Context app = c.getApplicationContext();
        String key = Secrets.get(app, Secrets.UNSPLASH_KEY);
        if (key.isEmpty()) throw new IOException("no Unsplash key on the TV");

        JSONObject photo;
        String download, raw;
        try {
            photo = new JSONObject(new String(getBytes(RANDOM, key), StandardCharsets.UTF_8));
            download = photo.getJSONObject("links").getString("download_location");
            raw = photo.getJSONObject("urls").getString("raw") + SIZE;
        } catch (JSONException e) {
            throw new IOException("Unsplash's answer wasn't as expected");
        }
        requireHost(download, API_HOST);
        requireHost(raw, IMAGE_HOST);

        // Unsplash asks to hear about each download; a failure there doesn't stop the photo.
        try {
            getBytes(download, key);
        } catch (IOException e) {
            AppLog.w("unsplash: download not reported: " + e.getMessage());
        }

        byte[] picture = NetPicture.get(raw);
        File dir = Photos.privateInbox(app);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("can't create the inbox");
        File part = new File(dir, "." + PREFIX + "part");
        try (OutputStream os = new FileOutputStream(part)) {
            os.write(picture);
        }
        File done = new File(dir, PREFIX + System.currentTimeMillis() + ".jpg");
        if (!part.renameTo(done)) throw new IOException("can't name the picture");

        if (Photos.importWaiting(app) == 0) return false;
        try {
            writeCredit(app, photo.getJSONObject("user").getString("name"), photo.getJSONObject("links").getString("html"));
        } catch (JSONException e) {
            AppLog.w("unsplash: no credit in the answer");
        }
        return true;
    }

    /** The photographer's name and the photo's Unsplash page, as the last photo was credited (null if none yet). */
    static String[] credit(Context c) {
        File f = new File(c.getFilesDir(), CREDIT);
        if (!f.isFile()) return null;
        try {
            String[] lines = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\n");
            return lines.length >= 2 ? new String[] {lines[0].trim(), lines[1].trim()} : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static void writeCredit(Context c, String name, String page) throws IOException {
        File part = new File(c.getFilesDir(), "." + CREDIT);
        try (OutputStream os = new FileOutputStream(part)) {
            os.write((name + "\n" + page + "\n").getBytes(StandardCharsets.UTF_8));
        }
        if (!part.renameTo(new File(c.getFilesDir(), CREDIT))) throw new IOException("can't save the credit");
    }

    private static void requireHost(String address, String host) throws IOException {
        URL url;
        try {
            url = new URL(address);
        } catch (IOException e) {
            throw new IOException("not an address");
        }
        if (!"https".equalsIgnoreCase(url.getProtocol()) || !host.equalsIgnoreCase(url.getHost())) {
            throw new IOException("unexpected address");
        }
    }

    /** A GET to Unsplash with the key: the answer's bytes, up to JSON_MAX. */
    private static byte[] getBytes(String address, String key) throws IOException {
        requireHost(address, address.startsWith("https://" + API_HOST) ? API_HOST : "");
        URL url = new URL(address);
        for (InetAddress host : InetAddress.getAllByName(url.getHost())) {
            if (!NetPicture.isPublic(host.getAddress())) throw new IOException("not a public host");
        }
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        if (!(c instanceof HttpsURLConnection)) throw new IOException("not https");
        try {
            c.setConnectTimeout(CONNECT_MS);
            c.setReadTimeout(READ_MS);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", "FreeMyTV");
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("Accept-Version", "v1");
            c.setRequestProperty("Authorization", "Client-ID " + key);
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("Unsplash answered " + code);
            try (InputStream in = c.getInputStream()) {
                return NetPicture.readAll(in, JSON_MAX, System.currentTimeMillis() + READ_MS * 2L);
            }
        } finally {
            c.disconnect();
        }
    }
}
