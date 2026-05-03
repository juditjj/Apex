package com.example.apex;

import android.media.MediaRecorder;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

public class MeshAudioManager {
    private MediaRecorder recorder;
    private String currentFilePath;
    private static final int MAX_PACKET_SIZE = 1024 * 4; // 4KB chunks for mesh stability

    public void startRecording(String path) throws IOException {
        currentFilePath = path;
        recorder = new MediaRecorder();
        recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.THREE_GPP);
        recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        recorder.setOutputFile(path);
        recorder.prepare();
        recorder.start();
    }

    public File stopRecording() {
        if (recorder != null) {
            try {
                recorder.stop();
            } catch (RuntimeException e) {
                // Often happens if recording is too short
                File f = new File(currentFilePath);
                if (f.exists()) f.delete();
                return null;
            } finally {
                recorder.release();
                recorder = null;
            }
            return new File(currentFilePath);
        }
        return null;
    }

    public List<byte[]> processAudioForMesh(File audioFile, String key) {
        byte[] fileBytes = readFile(audioFile);
        if (fileBytes == null) return new ArrayList<>();

        byte[] processedBytes = fileBytes;

        // 1. Encryption for Private Protocol
        if (key != null && !key.isEmpty()) {
            try {
                processedBytes = encryptAES(fileBytes, key);
            } catch (Exception e) {
                Log.e("MeshAudio", "Encryption Failed", e);
                return new ArrayList<>(); // Fail safe
            }
        }

        // 2. Fragmentation
        return fragmentData(processedBytes);
    }

    private byte[] readFile(File file) {
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[1024];
            int len;
            while ((len = fis.read(buf)) != -1) {
                bos.write(buf, 0, len);
            }
            return bos.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    private byte[] encryptAES(byte[] data, String seed) throws Exception {
        // Derive 32-byte key from seed
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] keyBytes = digest.digest(seed.getBytes("UTF-8"));
        SecretKeySpec secretKey = new SecretKeySpec(keyBytes, "AES");

        Cipher cipher = Cipher.getInstance("AES");
        cipher.init(Cipher.ENCRYPT_MODE, secretKey);
        return cipher.doFinal(data);
    }

    private List<byte[]> fragmentData(byte[] data) {
        List<byte[]> packets = new ArrayList<>();
        int offset = 0;
        while (offset < data.length) {
            int end = Math.min(data.length, offset + MAX_PACKET_SIZE);
            byte[] packet = Arrays.copyOfRange(data, offset, end);
            packets.add(packet);
            offset += MAX_PACKET_SIZE;
        }
        return packets;
    }
}