/*
 * ATLauncher - https://github.com/ATLauncher/ATLauncher
 * Copyright (C) 2013-2022 ATLauncher
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package com.atlauncher.writer;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import com.atlauncher.FileSystem;
import com.atlauncher.constants.Constants;
import com.atlauncher.data.Instance;
import com.atlauncher.data.MicrosoftAccount;
import com.atlauncher.data.minecraft.loaders.LoaderVersion;
import com.atlauncher.managers.LogManager;

/** Routes one game's merged stdout/stderr to the console and its shareable instance log. */
public final class MinecraftLog implements AutoCloseable {
    private static final Pattern IP = Pattern.compile("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final String EVENT_START = "<log4j:Event";
    private static final int MAX_EVENT_LENGTH = 1024 * 1024;

    private final MicrosoftAccount account;
    private final String username;
    private final String compactUuid;
    private final String baseDirectory = FileSystem.BASE_DIR.toAbsolutePath().toString();
    private final StringBuilder event = new StringBuilder();
    private final XMLInputFactory xml = XMLInputFactory.newFactory();
    private BufferedWriter writer;
    private long lastFlush;

    public MinecraftLog(Instance instance, MicrosoftAccount account, String username, String javaVersion) {
        this.account = account;
        this.username = username;
        this.compactUuid = account.uuid == null ? null : account.getUUIDNoDashes();
        // Minecraft emits standalone fragments with an unbound log4j prefix.
        xml.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, false);
        xml.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        xml.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);

        Path logs = instance.ROOT.resolve("logs");
        try {
            Files.createDirectories(logs);
            if (Files.isSymbolicLink(logs)) {
                throw new IOException("Instance logs directory is a symbolic link");
            }
            writer = Files.newBufferedWriter(logs.resolve("launcher_log.txt"), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS);
            LoaderVersion loader = instance.launcher.loaderVersion;
            writeSanitized("# Minecraft launcher log started at "
                + LocalDateTime.now(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                + "\n# Instance: " + redact(instance.launcher.name, true)
                + "\n# Launcher: " + Constants.LAUNCHER_NAME + " " + Constants.VERSION.toStringForLogging()
                + "\n# Minecraft: " + instance.getMinecraftVersion()
                + "\n# Loader: " + (loader == null ? "Vanilla" : loader.type + " " + loader.version)
                + "\n# Java: " + javaVersion + "\n\n");
        } catch (IOException | SecurityException e) {
            LogManager.warn("Unable to open launcher_log.txt: " + e.getMessage());
        }
    }

    public void accept(String line) {
        int start = line.indexOf(EVENT_START);
        int afterName = start + EVENT_START.length();
        if (start >= 0 && (afterName == line.length() || Character.isWhitespace(line.charAt(afterName))
            || line.charAt(afterName) == '>')) {
            flushIncompleteEvent();
            if (start > 0) {
                String prefix = line.substring(0, start);
                if (!prefix.trim().isEmpty()) {
                    plain(prefix);
                }
                line = line.substring(start);
            }
        } else if (event.length() == 0) {
            plain(line);
            return;
        }
        if (event.length() > 0) {
            event.append('\n');
        }
        event.append(line);
        if (line.contains("</log4j:Event>")) {
            String raw = event.toString();
            event.setLength(0);
            try {
                formatEvent(raw);
            } catch (XMLStreamException | IllegalArgumentException e) {
                plain(raw);
            }
        } else if (event.length() > MAX_EVENT_LENGTH) {
            flushIncompleteEvent();
        }
    }

    private void formatEvent(String raw) throws XMLStreamException {
        XMLStreamReader reader = xml.createXMLStreamReader(new StringReader(raw));
        try {
            reader.nextTag();
            String thread = reader.getAttributeValue(null, "thread");
            String level = reader.getAttributeValue(null, "level");
            String logger = reader.getAttributeValue(null, "logger");
            String timestamp = reader.getAttributeValue(null, "timestamp");
            String message = null;
            String throwable = null;
            while (reader.hasNext()) {
                reader.next();
                if (reader.isStartElement()) {
                    if ("log4j:Message".equals(reader.getLocalName())) {
                        message = reader.getElementText();
                    } else if ("log4j:Throwable".equals(reader.getLocalName())) {
                        throwable = reader.getElementText();
                    }
                }
            }
            if (message == null || thread == null || level == null) {
                plain(raw);
                return;
            }
            if (throwable != null && !throwable.isEmpty()) {
                message += "\n" + throwable;
            }
            Instant time = timestamp == null ? Instant.now() : Instant.ofEpochMilli(Long.parseLong(timestamp));
            String source = logger == null || logger.isEmpty() ? level : logger + "/" + level;
            writeSanitized(redact("[" + TIME.format(time.atZone(ZoneId.systemDefault())) + "] [" + thread + "] [" + source
                + "]: " + message, true));
            LogManager.minecraftLog4j(console(thread), console(level), console(message));
        } finally {
            reader.close();
        }
    }

    private void plain(String line) {
        String sanitized = redact(line, true);
        writeSanitized(sanitized);
        LogManager.minecraft(LogManager.showDebug ? console(line) : sanitized);
    }

    private String console(String text) {
        return redact(text, !LogManager.showDebug);
    }

    private static String replace(String text, String value, String replacement) {
        return value == null || value.isEmpty() ? text : text.replace(value, replacement);
    }

    private String redact(String text, boolean hideIdentity) {
        text = replace(text, account.getAccessToken(), "**ACCESSTOKEN**");
        if (hideIdentity) {
            text = replace(text, baseDirectory, "**USERSDIR**");
            text = replace(text, account.uuid, "**UUID**");
            text = replace(text, compactUuid, "**UUID**");
            text = replace(text, account.username, "**MINECRAFTUSERNAME**");
            text = replace(text, account.minecraftUsername, "**MINECRAFTUSERNAME**");
            text = replace(text, username, "**MINECRAFTUSERNAME**");
            text = IP.matcher(text).replaceAll("**IPADDRESS**");
        }
        return text;
    }

    private void writeSanitized(String text) {
        if (writer == null) {
            return;
        }
        try {
            writer.write(text);
            writer.write('\n');
            long now = System.nanoTime();
            if (lastFlush == 0 || now - lastFlush >= TimeUnit.MILLISECONDS.toNanos(250)) {
                writer.flush();
                lastFlush = now;
            }
        } catch (IOException e) {
            LogManager.warn("Unable to write launcher_log.txt: " + e.getMessage());
            closeWriter();
        }
    }

    private void flushIncompleteEvent() {
        if (event.length() > 0) {
            plain(event.toString());
            event.setLength(0);
        }
    }

    public void finish(int exitValue) {
        flushIncompleteEvent();
        writeSanitized("\n# Process exited with status: " + exitValue);
    }

    @Override
    public void close() {
        flushIncompleteEvent();
        closeWriter();
    }

    private void closeWriter() {
        if (writer != null) {
            try {
                writer.close();
            } catch (IOException e) {
                LogManager.warn("Unable to close launcher_log.txt: " + e.getMessage());
            }
            writer = null;
        }
    }
}
