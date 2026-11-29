package top.niunaijun.blackbox.utils;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.os.Environment;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class LogSender {
    private static final String TAG = "LogSender";
    private static final String API_URL_TEMPLATE = "https://logs-sender-api.vercel.app/api/%s/upload";
    private static final String SHARE_FOLDER_NAME = "BlackBoxShare";

    public static File captureFullProcessLogToShare(Context context, String prefix) {
        try {
            File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            File shareDir = new File(downloads, SHARE_FOLDER_NAME);
            if (!shareDir.exists() && !shareDir.mkdirs()) {
                Slog.w(TAG, "Cannot create share dir: " + shareDir.getAbsolutePath());
                return null;
            }

            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            String safePrefix = (prefix == null || prefix.trim().isEmpty()) ? "blackbox_process" : prefix.trim();
            File outFile = new File(shareDir, safePrefix + "_" + stamp + ".txt");

            Process proc = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-v", "threadtime"});
            try (InputStream in = proc.getInputStream();
                 OutputStream out = new FileOutputStream(outFile, false)) {
                byte[] buf = new byte[16384];
                int read;
                while ((read = in.read(buf)) != -1) {
                    out.write(buf, 0, read);
                }
                out.flush();
            }
            try {
                proc.waitFor();
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }

            if (context != null && outFile.exists()) {
                MediaScannerConnection.scanFile(
                        context.getApplicationContext(),
                        new String[]{outFile.getAbsolutePath()},
                        new String[]{"text/plain"},
                        null
                );
            }
            return outFile.exists() ? outFile : null;
        } catch (Throwable t) {
            Slog.e(TAG, "Failed capturing full process log: " + t.getMessage(), t);
            return null;
        }
    }

    public static String captureAndSend(Context context, String chatId, String caption) {
        File logFile = captureFullProcessLogToShare(context, "blackbox_full");
        if (logFile == null || !logFile.exists()) {
            return "Failed to capture log file";
        }
        String err = send(chatId, logFile, caption);
        if (err != null) {
            return "Saved locally: " + logFile.getAbsolutePath() + " | Upload error: " + err;
        }
        return "Sent & saved: " + logFile.getAbsolutePath();
    }

    public static String send(String chatId, File logFile, String caption) {
        if (chatId == null || chatId.isEmpty()) {
            Slog.w(TAG, "Chat ID invalid, cannot send logs");
            return "Invalid Chat ID";
        }
        if (logFile == null || !logFile.exists()) {
            Slog.w(TAG, "Log file not found: " + logFile);
            return "Log file not found";
        }

        String urlString = String.format(API_URL_TEMPLATE, chatId);
        String boundary = "*****" + System.currentTimeMillis() + "*****";
        String twoHyphens = "--";
        String lineEnd = "\r\n";

        try {
            Slog.d(TAG, "Sending logs to: " + urlString);
            URL url = new URL(urlString);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();

            connection.setDoInput(true);
            connection.setDoOutput(true);
            connection.setUseCaches(false);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Connection", "Keep-Alive");
            connection.setRequestProperty("Content-Type", "multipart/form-data;boundary=" + boundary);

            DataOutputStream dos = new DataOutputStream(connection.getOutputStream());

            if (caption != null) {
                dos.writeBytes(twoHyphens + boundary + lineEnd);
                dos.writeBytes("Content-Disposition: form-data; name=\"caption\"" + lineEnd);
                dos.writeBytes(lineEnd);
                dos.write(caption.getBytes(StandardCharsets.UTF_8));
                dos.writeBytes(lineEnd);
            }

            dos.writeBytes(twoHyphens + boundary + lineEnd);
            dos.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"" + logFile.getName() + "\"" + lineEnd);
            dos.writeBytes("Content-Type: text/plain" + lineEnd);
            dos.writeBytes(lineEnd);

            try (FileInputStream fis = new FileInputStream(logFile)) {
                byte[] buffer = new byte[8192];
                int bytesRead;
                while ((bytesRead = fis.read(buffer)) != -1) {
                    dos.write(buffer, 0, bytesRead);
                }
            }
            dos.writeBytes(lineEnd);
            dos.writeBytes(twoHyphens + boundary + twoHyphens + lineEnd);
            dos.flush();
            dos.close();

            int responseCode = connection.getResponseCode();
            if (responseCode == 200 || responseCode == 201) {
                Slog.d(TAG, "Logs sent successfully: " + responseCode);
                return null;
            } else {
                String errorMsg = "HTTP " + responseCode;
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(connection.getErrorStream(), StandardCharsets.UTF_8))) {
                    String line;
                    StringBuilder response = new StringBuilder();
                    while ((line = br.readLine()) != null) {
                        response.append(line);
                    }
                    errorMsg += ": " + response.toString();
                    Slog.e(TAG, "Failed to send logs. " + errorMsg);
                } catch (Exception e) {
                    Slog.e(TAG, "Failed to send logs. Response Code: " + responseCode);
                }
                return errorMsg;
            }
        } catch (Exception e) {
            Slog.e(TAG, "Error sending logs: " + e.getMessage(), e);
            return "Exception: " + e.getMessage();
        }
    }
}