package com.retroplay.data.rom;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Repair references only inside the extracted copy, never in the original archive. */
final class CueTracks {
    private static final Pattern FILE = Pattern.compile("(?im)^\\s*FILE\\s+\"([^\"\\r\\n]+)\"\\s+BINARY\\b");
    private CueTracks() {}

    static void repair(File cue) throws IOException {
        if (cue.length() > 262144) return;
        String stem = cue.getName().substring(0, cue.getName().length() - 4);
        File paired = new File(cue.getParentFile(), stem + ".bin");

        byte[] bytes = Files.readAllBytes(cue.toPath());
        Charset charset = StandardCharsets.UTF_8;
        String text = new String(bytes, charset);
        if (!Arrays.equals(bytes, text.getBytes(charset))) {
            charset = StandardCharsets.ISO_8859_1;
            text = new String(bytes, charset);
        }
        // The archive extractor stores tracks side by side. Keep the order of FILE entries.
        File folder = cue.getParentFile();
        File[] tracks = folder.listFiles(f -> f.isFile() && f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".bin"));
        if (tracks == null) throw new IOException("Falha ao ler as trilhas");
        text = text.startsWith("\uFEFF") ? text.substring(1) : text;
        Matcher match = FILE.matcher(text);
        int count = 0;
        while (match.find()) count++;
        if (count == 0) return;
        match.reset();
        StringBuffer fixed = new StringBuffer();
        while (match.find()) {
            String path = match.group(1).replace('\\', '/');
            String name = path.substring(path.lastIndexOf('/') + 1);
            File found = new File(folder, name);
            if (!found.isFile()) {
                File other = null;
                for (File f : tracks) {
                    if (f.getName().equalsIgnoreCase(name)) {
                        if (other != null) throw new IOException("Trilha ambígua");
                        other = f;
                    }
                }
                if (other != null) found = other;
                else if (count == 1 && paired.isFile()) found = paired;
                else if (count == 1 && tracks.length == 1 && folder.listFiles(f -> f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".cue")).length == 1) found = tracks[0];
                else throw new IOException("Trilha ausente no disco");
            }
            if (found.length() == 0) throw new IOException("Trilha vazia");
            String replacement = text.substring(match.start(), match.start(1)) + found.getName()
                    + text.substring(match.end(1), match.end());
            match.appendReplacement(fixed, Matcher.quoteReplacement(replacement));
        }
        match.appendTail(fixed);
        byte[] updated = fixed.toString().getBytes(StandardCharsets.UTF_8);
        if (!Arrays.equals(bytes, updated)) Files.write(cue.toPath(), updated);
    }
}
