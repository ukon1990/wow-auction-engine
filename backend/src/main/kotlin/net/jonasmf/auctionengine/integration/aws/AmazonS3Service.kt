package net.jonasmf.auctionengine.integration.aws

import aws.sdk.kotlin.services.s3.S3Client
import aws.sdk.kotlin.services.s3.model.GetObjectRequest
import aws.sdk.kotlin.services.s3.model.HeadObjectRequest
import aws.sdk.kotlin.services.s3.model.ListObjectsV2Request
import aws.sdk.kotlin.services.s3.model.NoSuchKey
import aws.sdk.kotlin.services.s3.model.NotFound
import aws.sdk.kotlin.services.s3.model.PutObjectRequest
import aws.smithy.kotlin.runtime.content.asByteStream
import aws.smithy.kotlin.runtime.content.toByteArray
import aws.smithy.kotlin.runtime.content.writeToFile
import kotlinx.coroutines.runBlocking
import net.jonasmf.auctionengine.config.AmazonS3ClientFactory
import net.jonasmf.auctionengine.config.BucketConfig
import net.jonasmf.auctionengine.config.JsonMappers
import net.jonasmf.auctionengine.config.WaeS3Properties
import net.jonasmf.auctionengine.constant.Region
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import java.util.zip.GZIPOutputStream

@Service
class AmazonS3Service(
    private val amazonS3: S3Client,
    private val amazonS3ClientFactory: AmazonS3ClientFactory,
    private val s3Properties: WaeS3Properties,
    @Value("\${spring.cloud.aws.s3.endpoint:}")
    private val s3Endpoint: String,
) {
    private val logger: Logger = LoggerFactory.getLogger(AmazonS3Service::class.java)

    /**
     * Serializes an object to JSON, writes it to a gzip file, and uploads the file to S3.
     *
     * @param data Object to serialize and upload.
     * @param path Path where the gzip file will be stored temporarily.
     */
    private fun serializeCompressAndUpload(
        path: String,
        data: Any,
    ): File {
        val mapper = JsonMappers.storage
        val filePath = Paths.get("/tmp/$path.gz")
        // Ensure directories for the file path exist
        Files.createDirectories(filePath.parent)

        // Serialize data to JSON and compress to GZIP
        GZIPOutputStream(
            Files.newOutputStream(
                filePath,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
            ),
        ).use { gzipOutputStream ->
            val jsonData = mapper.writeValueAsBytes(data)
            gzipOutputStream.write(jsonData)
        }

        // Upload the compressed file to S3
        return filePath.toFile()
    }

    private fun compressFile(
        path: String,
        source: Path,
    ): File {
        val filePath = Paths.get("/tmp/$path.gz")
        Files.createDirectories(filePath.parent)

        Files.newInputStream(source).use { input ->
            GZIPOutputStream(
                Files.newOutputStream(
                    filePath,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                ),
            ).use { gzipOutputStream ->
                input.copyTo(gzipOutputStream)
            }
        }

        return filePath.toFile()
    }

    fun uploadFile(
        region: Region,
        path: String,
        data: Any,
    ): String? {
        val file = serializeCompressAndUpload(path, data)
        return uploadLocalFile(region, path, file)
    }

    fun uploadCompressedFile(
        region: Region,
        path: String,
        source: Path,
    ): String? {
        val file = compressFile(path, source)
        return try {
            uploadLocalFile(region, path, file)
        } finally {
            file.delete()
        }
    }

    private fun uploadLocalFile(
        region: Region,
        path: String,
        file: File,
    ): String? {
        val fileName = "engine/$path.gz"
        val bucketConfig = s3Properties.bucketFor(region)
        val bucketName = bucketConfig.name
        val s3Client = clientFor(bucketConfig.bucketRegion)
        runBlocking {
            s3Client.putObject(
                PutObjectRequest {
                    bucket = bucketName
                    key = fileName
                    body = file.asByteStream()
                },
            )
        }
        val url =
            if (s3Endpoint.isBlank()) {
                "https://$bucketName.s3.${bucketConfig.bucketRegion}.amazonaws.com/$fileName"
            } else {
                "${s3Endpoint.trimEnd('/')}/$bucketName/$fileName"
            }
        logger.info("Uploaded file to $url")
        return url
    }

    fun objectExists(
        region: Region,
        key: String,
    ): Boolean {
        val bucketConfig = s3Properties.bucketFor(region)
        val bucketName = bucketConfig.name
        val s3Client = clientFor(bucketConfig.bucketRegion)
        return runBlocking {
            try {
                s3Client.headObject(
                    HeadObjectRequest {
                        bucket = bucketName
                        this.key = key
                    },
                )
                true
            } catch (_: NotFound) {
                false
            }
        }
    }

    /** The user metadata of [key], or null when there is no such object. */
    fun objectMetadata(
        region: Region,
        key: String,
    ): Map<String, String>? {
        val bucketConfig = s3Properties.bucketFor(region)
        return runBlocking {
            try {
                clientFor(bucketConfig.bucketRegion)
                    .headObject(
                        HeadObjectRequest {
                            bucket = bucketConfig.name
                            this.key = key
                        },
                    ).metadata
                    .orEmpty()
            } catch (_: NotFound) {
                null
            }
        }
    }

    /** Writes [bytes] to [key]; [contentEncoding], [cacheControl] and user [metadata] are set when given. */
    fun uploadBytes(
        region: Region,
        key: String,
        bytes: ByteArray,
        contentType: String,
        contentEncoding: String? = null,
        cacheControl: String? = null,
        metadata: Map<String, String> = emptyMap(),
    ): String {
        val bucketConfig = s3Properties.bucketFor(region)
        val bucketName = bucketConfig.name
        val s3Client = clientFor(bucketConfig.bucketRegion)
        runBlocking {
            ByteArrayInputStream(bytes).use { input ->
                s3Client.putObject(
                    PutObjectRequest {
                        bucket = bucketName
                        this.key = key
                        this.contentType = contentType
                        this.contentEncoding = contentEncoding
                        this.cacheControl = cacheControl
                        this.metadata = metadata.ifEmpty { null }
                        body = input.asByteStream(bytes.size.toLong())
                    },
                )
            }
        }
        val url = publicUrl(region, key)
        logger.debug("Uploaded media to $url")
        return url
    }

    fun publicUrl(
        region: Region,
        key: String,
    ): String {
        val bucketConfig = s3Properties.bucketFor(region)
        val bucketName = bucketConfig.name
        return if (s3Endpoint.isBlank()) {
            "https://$bucketName.s3.${bucketConfig.bucketRegion}.amazonaws.com/$key"
        } else {
            "${s3Endpoint.trimEnd('/')}/$bucketName/$key"
        }
    }

    fun getFile(
        region: Region,
        path: String,
    ): Path =
        runBlocking {
            val bucketConfig = s3Properties.bucketFor(region)
            clientFor(bucketConfig.bucketRegion).getObject(
                GetObjectRequest {
                    bucket = bucketConfig.name
                    key = path
                },
            ) { response ->
                val file = Paths.get("/tmp/$path")
                Files.createDirectories(file.parent)
                val body = checkNotNull(response.body) { "S3 object body was empty for key $path" }
                body.writeToFile(file)
                file
            }
        }

    /** The object's bytes, or null when there is none. */
    fun getBytes(
        region: Region,
        key: String,
    ): ByteArray? =
        runBlocking {
            val bucketConfig = s3Properties.bucketFor(region)
            try {
                clientFor(bucketConfig.bucketRegion).getObject(
                    GetObjectRequest {
                        bucket = bucketConfig.name
                        this.key = key
                    },
                ) { it.body?.toByteArray() }
            } catch (_: NoSuchKey) {
                null
            }
        }

    /** Every key under [prefix]. */
    fun listKeys(
        region: Region,
        prefix: String,
    ): List<String> = mutableListOf<String>().also { keys -> forEachObject(s3Properties.bucketFor(region), prefix) { key, _ -> keys += key } }

    /** The "folders" directly under [prefix] (common prefixes up to the next `/`, with it); one LIST request per 1,000. */
    fun listFolders(
        region: Region,
        prefix: String,
    ): List<String> =
        runBlocking {
            val bucketConfig = s3Properties.bucketFor(region)
            val client = clientFor(bucketConfig.bucketRegion)
            val folders = mutableListOf<String>()
            var token: String? = null
            do {
                val page =
                    client.listObjectsV2(
                        ListObjectsV2Request {
                            bucket = bucketConfig.name
                            this.prefix = prefix
                            delimiter = "/"
                            continuationToken = token
                        },
                    )
                page.commonPrefixes.orEmpty().mapNotNullTo(folders) { it.prefix }
                token = page.nextContinuationToken
            } while (page.isTruncated == true)
            folders
        }

    /** Calls [action] with the key and size of every object under [prefix]; returns the LIST requests made (one per 1,000 objects). */
    fun forEachObject(
        bucketConfig: BucketConfig,
        prefix: String,
        action: (key: String, size: Long) -> Unit,
    ): Int =
        runBlocking {
            val client = clientFor(bucketConfig.bucketRegion)
            var token: String? = null
            var requests = 0
            do {
                val page =
                    client.listObjectsV2(
                        ListObjectsV2Request {
                            bucket = bucketConfig.name
                            this.prefix = prefix
                            continuationToken = token
                        },
                    )
                requests++
                page.contents.orEmpty().forEach { obj -> obj.key?.let { action(it, obj.size ?: 0) } }
                token = page.nextContinuationToken
            } while (page.isTruncated == true)
            requests
        }

    private fun clientFor(region: String): S3Client =
        if (s3Endpoint.isBlank()) {
            amazonS3ClientFactory.create(region)
        } else {
            amazonS3
        }
}
