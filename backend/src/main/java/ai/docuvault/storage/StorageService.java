package ai.docuvault.storage;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

/**
 * Abstraction over blob storage. The local implementation writes to disk;
 * an S3 implementation can be swapped in for cloud deployments.
 */
public interface StorageService {

    /**
     * Stores the file and returns the storage path used to retrieve it later.
     */
    String store(MultipartFile file, String key);

    Resource load(String storagePath);

    void delete(String storagePath);
}
