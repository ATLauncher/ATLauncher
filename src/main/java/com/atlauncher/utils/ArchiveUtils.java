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
package com.atlauncher.utils;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Enumeration;

import javax.annotation.Nullable;

import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveOutputStream;
import org.apache.commons.compress.archivers.ArchiveStreamFactory;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.IOUtils;
import org.zeroturnaround.zip.MaliciousZipException;
import org.zeroturnaround.zip.NameMapper;
import org.zeroturnaround.zip.ZipException;
import org.zeroturnaround.zip.ZipUtil;

import com.atlauncher.managers.LogManager;

public class ArchiveUtils {
    public static boolean archiveContainsFile(Path archivePath, String file) {
        try {
            return ZipUtil.containsEntry(archivePath.toFile(), file);
        } catch (Throwable t) {
            // allow this to fail as we can fallback to Apache Commons library
            LogManager.error("Failed to check if archive contains file in " + archivePath.toAbsolutePath());
        }

        try (ZipFile zf = ZipFile.builder().setPath(archivePath).get()) {
            return zf.getEntry(file) != null;
        } catch (Exception e) {
            LogManager.logStackTrace(e);
        }

        return false;
    }

    /**
     * Creates an input stream from the provided path.
     * This will handle if the path is a URI.
     *
     * @param archivePath Path to create an input stream for.
     * @return Input stream if successful, null otherwise
     */
    public static @Nullable InputStream createInputStream(Path archivePath) {
        InputStream is = null;

        try {
            if (archivePath.toString().startsWith("file:")) {
                is = new URL(archivePath.toString()).openStream();
            } else {
                is = Files.newInputStream(archivePath);
            }
        } catch (Exception e) {
            LogManager.logStackTrace(e);
        }

        return is;
    }

    public static String getFile(Path archivePath, String file) {
        try {
            byte[] contents = ZipUtil.unpackEntry(createInputStream(archivePath), file);

            if (contents != null) {
                return new String(contents, StandardCharsets.UTF_8);
            }
        } catch (Throwable t) {
            LogManager.logStackTrace(t);
            // allow this to fail as we can fallback to Apache Commons library
            LogManager.debug(
                    "Failed to get contents of file in " + archivePath.toAbsolutePath() + ". Trying fallback method");
        }

        String contents = null;

        try (ZipFile zf = ZipFile.builder().setPath(archivePath).get()) {
            ZipArchiveEntry entry = zf.getEntry(file);
            if (entry != null) {
                try (InputStream is = zf.getInputStream(entry)) {
                    contents = new String(IOUtils.toByteArray(is), StandardCharsets.UTF_8);
                }
            }
        } catch (Exception e) {
            LogManager.logStackTrace(e);
        }

        return contents;
    }

    public static boolean extract(Path archivePath, Path extractToPath) {
        return extract(archivePath, extractToPath, name -> name);
    }

    public static boolean extract(Path archivePath, Path extractToPath, NameMapper nameMapper) {
        Path root = extractToPath.toAbsolutePath().normalize();
        try {
            ZipUtil.unpack(archivePath.toFile(), root.toFile(), name -> {
                String mapped = nameMapper.map(name);
                if (mapped == null) {
                    return null;
                }
                try {
                    return root.relativize(resolveEntry(root, mapped)).toString();
                } catch (IllegalArgumentException e) {
                    throw new MaliciousZipException(root.toFile(), mapped);
                }
            });
            return true;
        } catch (MaliciousZipException e) {
            LogManager.logStackTrace(e);
            return false;
        } catch (ZipException | IllegalArgumentException e) {
            // Java's ZIP decoder can throw IllegalArgumentException for malformed entry names (#474).
            LogManager.error("Failed to extract " + archivePath.toAbsolutePath() + ". Trying fallback method");
        }

        return extractWithCommons(archivePath, root, nameMapper);
    }

    private static Path resolveEntry(Path root, String name) {
        try {
            return FileUtils.resolveInside(root, name);
        } catch (InvalidPathException e) {
            // Some packs decode with characters that Windows cannot represent in filenames (#474).
            String cleaned = name.replaceAll("[:*?\"<>|]", "");
            Path target = FileUtils.resolveInside(root, cleaned);
            LogManager.warn(String.format("Invalid archive path '%s'. Renaming to '%s'", name, cleaned));
            return target;
        }
    }

    static boolean extractWithCommons(Path archivePath, Path extractToPath, NameMapper nameMapper) {
        try (ZipFile zf = ZipFile.builder().setPath(archivePath).get()) {
            Enumeration<ZipArchiveEntry> entries = zf.getEntries();
            while (entries.hasMoreElements()) {
                ZipArchiveEntry entry = entries.nextElement();

                String fileName = nameMapper.map(entry.getName());

                if (fileName == null) {
                    continue;
                }

                File f = resolveEntry(extractToPath, fileName).toFile();
                if (entry.isDirectory()) {
                    if (!f.isDirectory() && !f.mkdirs()) {
                        throw new IOException("Failed to create directory " + f);
                    }
                } else {
                    File parent = f.getParentFile();
                    if (!parent.isDirectory() && !parent.mkdirs()) {
                        throw new IOException("Failed to create directory " + parent);
                    }
                    try (InputStream is = zf.getInputStream(entry);
                            OutputStream o = Files.newOutputStream(f.toPath())) {
                        IOUtils.copy(is, o);
                    }
                }
            }
        } catch (Exception e) {
            LogManager.logStackTrace(e);
            return false;
        }

        return true;
    }

    public static boolean createZip(Path pathToCompress, Path archivePath) {
        return createZip(pathToCompress, archivePath, name -> name);
    }

    public static boolean createZip(Path pathToCompress, Path archivePath, NameMapper nameMapper) {
        try {
            ZipUtil.pack(pathToCompress.toFile(), archivePath.toFile(), nameMapper);
            return true;
        } catch (Throwable t) {
            // allow this to fail as we can fallback to Apache Commons library
            LogManager.error("Failed to create zip " + archivePath.toAbsolutePath() + " from "
                    + pathToCompress.toAbsolutePath());
        }

        // TODO, It seems that exports currently do not use dbus for dir sel,
        // it would be optimal to be aware the below line will cause problems
        // once dbus is setup for export as well
        try (OutputStream os = Files.newOutputStream(archivePath);
             ArchiveOutputStream aos = new ArchiveStreamFactory().createArchiveOutputStream("ZIP", os)) {

            Files.walkFileTree(pathToCompress, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    // only copy files, no symbolic links or directories
                    if (attributes.isSymbolicLink() || attributes.isDirectory()) {
                        return FileVisitResult.CONTINUE;
                    }

                    // get filename
                    String fileName = nameMapper.map(pathToCompress.relativize(file).toString());

                    if (fileName == null) {
                        return FileVisitResult.CONTINUE;
                    }

                    try {
                        ArchiveEntry entry = aos.createArchiveEntry(file.toFile(), fileName);
                        aos.putArchiveEntry(entry);
                        Files.copy(file, aos);
                        aos.closeArchiveEntry();

                    } catch (IOException e) {
                        LogManager.logStackTrace(String.format("Unable to add %s to zip", file), e);
                    }

                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    LogManager.logStackTrace(String.format("Unable to add %s to zip", file), e);
                    return FileVisitResult.CONTINUE;
                }

            });
        } catch (Exception e) {
            LogManager.logStackTrace(e);
            return false;
        }

        return true;
    }
}
