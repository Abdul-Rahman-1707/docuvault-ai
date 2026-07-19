package ai.docuvault.storage;

import ai.docuvault.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.IOException;

/**
 * S3-backed blob storage for cloud deployments. Credentials come from the
 * default AWS provider chain (IAM task role on ECS, env vars locally).
 * Activated with docuvault.storage.type=s3.
 */
@Service
@ConditionalOnProperty(prefix = "docuvault.storage", name = "type", havingValue = "s3")
public class S3StorageService implements StorageService {

    private final S3Client s3;
    private final String bucket;

    public S3StorageService(
            @Value("${docuvault.storage.s3.bucket}") String bucket,
            @Value("${docuvault.storage.s3.region}") String region) {
        this.bucket = bucket;
        this.s3 = S3Client.builder().region(Region.of(region)).build();
    }

    @Override
    public String store(MultipartFile file, String key) {
        try {
            s3.putObject(
                    PutObjectRequest.builder()
                            .bucket(bucket)
                            .key(key)
                            .contentType(file.getContentType())
                            .build(),
                    RequestBody.fromInputStream(file.getInputStream(), file.getSize()));
            return key;
        } catch (IOException | S3Exception e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to store file");
        }
    }

    @Override
    public Resource load(String storagePath) {
        return new InputStreamResource(
                s3.getObject(GetObjectRequest.builder().bucket(bucket).key(storagePath).build()));
    }

    @Override
    public void delete(String storagePath) {
        try {
            s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(storagePath).build());
        } catch (S3Exception ignored) {
            // Best-effort cleanup; orphaned objects are reaped by lifecycle rules.
        }
    }
}
