package com.prdmanage.module.file;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
class PrivateFileStorage {

    private final Path root;

    PrivateFileStorage(FileSettings settings) {
        this.root = settings.root;
    }

    OutputStream openStage(String key) throws IOException {
        var options = Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
        if (root.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.createDirectories(root, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            return Channels.newOutputStream(Files.newByteChannel(path(key, ".part"), options,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))));
        }
        Files.createDirectories(root);
        return Files.newOutputStream(path(key, ".part"), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS);
    }

    void publish(String key) throws IOException {
        Files.move(path(key, ".part"), path(key, ""), StandardCopyOption.ATOMIC_MOVE);
    }

    InputStream read(String key) throws IOException {
        return Files.newInputStream(path(key, ""), LinkOption.NOFOLLOW_LINKS);
    }

    void discardStage(String key) throws IOException {
        Files.deleteIfExists(path(key, ".part"));
    }

    void remove(String key) throws IOException {
        if (Files.notExists(root, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Files.deleteIfExists(path(key, ""));
        discardStage(key);
    }

    private Path path(String key, String suffix) throws IOException {
        if (!key.matches("[0-9a-f]{32}") || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("无效的文件存储目录或索引");
        }
        return root.resolve(key + suffix);
    }
}
