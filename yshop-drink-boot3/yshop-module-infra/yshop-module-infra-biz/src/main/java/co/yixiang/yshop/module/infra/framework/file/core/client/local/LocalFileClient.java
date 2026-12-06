package co.yixiang.yshop.module.infra.framework.file.core.client.local;

import co.yixiang.yshop.module.infra.framework.file.core.client.AbstractFileClient;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;

/**
 * 本地文件客户端
 *
 * @author yshop
 */
public class LocalFileClient extends AbstractFileClient<LocalFileClientConfig> {

    public LocalFileClient(Long id, LocalFileClientConfig config) {
        super(id, config);
    }

    @Override
    protected void doInit() {
        // 补全风格。例如说 Linux 是 /，Windows 是 \
        if (!config.getBasePath().endsWith(File.separator)) {
            config.setBasePath(config.getBasePath() + File.separator);
        }
    }

    @Override
    public String upload(byte[] content, String path, String type) throws IOException {
        // 执行写入
        Path filePath = getFilePath(path);
        Files.createDirectories(filePath.getParent());
        filePath = getFilePath(path);
        try (SeekableByteChannel channel = Files.newByteChannel(filePath,
                Set.of(StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                        StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS))) {
            ByteBuffer bytes = ByteBuffer.wrap(content);
            while (bytes.hasRemaining()) channel.write(bytes);
        }
        // 拼接返回路径
        return super.formatFileUrl(config.getDomain(), path);
    }

    @Override
    public void delete(String path) throws IOException {
        Files.deleteIfExists(getFilePath(path));
    }

    @Override
    public byte[] getContent(String path) throws IOException {
        try (var input = Files.newInputStream(getFilePath(path), LinkOption.NOFOLLOW_LINKS)) {
            return input.readAllBytes();
        }
    }

    private Path getFilePath(String path) {
        if (path == null || path.isBlank() || path.contains("\\") || path.matches("^[A-Za-z]:.*")) {
            throw new IllegalArgumentException("A relative storage file path is required");
        }
        Path relative = Path.of(path);
        Path root = Path.of(config.getBasePath()).toAbsolutePath().normalize();
        Path target = root.resolve(relative).normalize();
        if (relative.isAbsolute() || target.equals(root) || !target.startsWith(root)) {
            throw new IllegalArgumentException("File path escapes the storage root");
        }
        // Storage configuration is trusted; user paths may not traverse existing symlinks.
        Path current = root;
        if (Files.isSymbolicLink(current)) throw new IllegalArgumentException("Symbolic storage paths are forbidden");
        for (Path part : root.relativize(target)) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current)) throw new IllegalArgumentException("Symbolic storage paths are forbidden");
        }
        if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Storage operations require a file, not a directory");
        }
        return target;
    }

}
