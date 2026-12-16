/*
 * vertigo - application development platform
 *
 * Copyright (C) 2013-2026, Vertigo.io, team@vertigo.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.vertigo.datastore.filestore.s3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import javax.inject.Inject;

import org.h2.Driver;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import io.minio.GetObjectTagsArgs;
import io.minio.ListObjectsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.RemoveBucketArgs;
import io.minio.RemoveObjectArgs;
import io.minio.Result;
import io.minio.messages.Item;
import io.vertigo.commons.CommonsFeatures;
import io.vertigo.commons.transaction.VTransactionWritable;
import io.vertigo.connectors.s3.S3Connector;
import io.vertigo.connectors.s3.S3Features;
import io.vertigo.core.lang.Assertion;
import io.vertigo.core.node.config.BootConfig;
import io.vertigo.core.node.config.DefinitionProviderConfig;
import io.vertigo.core.node.config.ModuleConfig;
import io.vertigo.core.node.config.NodeConfig;
import io.vertigo.core.param.Param;
import io.vertigo.core.plugins.resource.classpath.ClassPathResourceResolverPlugin;
import io.vertigo.database.DatabaseFeatures;
import io.vertigo.database.impl.sql.vendor.h2.H2DataBase;
import io.vertigo.datamodel.DataModelFeatures;
import io.vertigo.datamodel.impl.smarttype.ModelDefinitionProvider;
import io.vertigo.datamodel.task.TaskManager;
import io.vertigo.datastore.DataStoreFeatures;
import io.vertigo.datastore.TestUtil;
import io.vertigo.datastore.entitystore.sql.SqlUtil;
import io.vertigo.datastore.filestore.AbstractFileStoreManagerTest;
import io.vertigo.datastore.filestore.data.DtDefinitions;
import io.vertigo.datastore.filestore.data.TestSmartTypes;
import io.vertigo.datastore.filestore.data.domain.fileinfo.FileInfoS3;
import io.vertigo.datastore.filestore.data.domain.fileinfo.FileInfoTemp;
import io.vertigo.datastore.filestore.model.FileInfo;
import io.vertigo.datastore.filestore.model.VFile;

/**
 * Test of the S3 file store, on a S3 server (MinIO for example) : run when the env S3_ENDPOINT is set (url of the server),
 * with the env S3_ACCESS_KEY and S3_SECRET_KEY. Each test uses its own bucket, removed at the end of the test.
 */
@EnabledIfEnvironmentVariable(named = "S3_ENDPOINT", matches = ".+")
public final class S3FileStoreManagerTest extends AbstractFileStoreManagerTest {

	@Inject
	private TaskManager taskManager;
	@Inject
	private S3Connector s3Connector;

	private String bucketName;

	@Override
	protected void doSetUp() throws Exception {
		SqlUtil.execRequests(
				transactionManager,
				taskManager,
				List.of(
						" create table VX_FILE_INFO(FIL_ID BIGINT , FILE_NAME varchar(255), MIME_TYPE varchar(255), LENGTH BIGINT, LAST_MODIFIED date, FILE_PATH varchar(255), FILE_DATA BLOB)",
						" create sequence SEQ_VX_FILE_INFO start with 10001 increment by 1"),
				"TkInitMain",
				Optional.empty());
		getS3Client().makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
	}

	@Override
	protected void doTearDown() throws Exception {
		for (final Item item : listObjects()) {
			getS3Client().removeObject(RemoveObjectArgs.builder().bucket(bucketName).object(item.objectName()).build());
		}
		getS3Client().removeBucket(RemoveBucketArgs.builder().bucket(bucketName).build());
		SqlUtil.execRequests(
				transactionManager,
				taskManager,
				Arrays.asList(
						" drop table if exists VX_FILE_INFO ",
						" drop sequence if exists SEQ_VX_FILE_INFO"),
				"TkShutDown",
				Optional.empty());
	}

	@Override
	protected NodeConfig buildNodeConfig() {
		Assertion.check()
				.isNotBlank(System.getenv("S3_ACCESS_KEY"), "S3_ENDPOINT is set : the env S3_ACCESS_KEY must be set too")
				.isNotBlank(System.getenv("S3_SECRET_KEY"), "S3_ENDPOINT is set : the env S3_SECRET_KEY must be set too");
		//---
		bucketName = "vertigo-test-" + UUID.randomUUID();
		return NodeConfig.builder()
				.withBoot(BootConfig.builder()
						.withLocales("fr_FR")
						.addPlugin(ClassPathResourceResolverPlugin.class)
						.build())
				.addModule(new CommonsFeatures()
						.withScript()
						.withJaninoScript()
						.build())
				.addModule(new DatabaseFeatures()
						.withSqlDataBase()
						.withC3p0(
								Param.of("dataBaseClass", H2DataBase.class.getCanonicalName()),
								Param.of("jdbcDriver", Driver.class.getCanonicalName()),
								Param.of("jdbcUrl", "jdbc:h2:mem:database"))
						.build())
				.addModule(new S3Features()
						.withConfig(
								Param.of("endpointURL", System.getenv("S3_ENDPOINT")),
								Param.of("accessKey", System.getenv("S3_ACCESS_KEY")),
								Param.of("secretKey", System.getenv("S3_SECRET_KEY")))
						.build())
				.addModule(new DataModelFeatures().build())
				.addModule(new DataStoreFeatures()
						.withCache()
						.withMemoryCache()
						.withEntityStore()
						.withFileStore()
						.withSqlEntityStore()
						.withS3FileStore(
								Param.of("storeDtName", "DtVxFileInfo"),
								Param.of("bucket", bucketName),
								Param.of("fileInfoClass", FileInfoS3.class.getName()))
						.withFsFullFileStore(
								Param.of("name", "temp"),
								Param.of("path", "${java.io.tmpdir}/testVertigo/"),
								Param.of("purgeDelayMinutes", "0"),
								Param.of("fileInfoClass", FileInfoTemp.class.getName()))
						.build())
				.addModule(ModuleConfig.builder("definition")
						.addDefinitionProvider(DefinitionProviderConfig.builder(ModelDefinitionProvider.class)
								.addDefinitionResource("smarttypes", TestSmartTypes.class.getName())
								.addDefinitionResource("dtobjects", DtDefinitions.class.getName())
								.build())
						.build())
				.build();
	}

	@Override
	protected FileInfo createFileInfo(final VFile vFile) {
		return new FileInfoS3(vFile);
	}

	/**
	 * A file created in a committed transaction is an object of the bucket, tagged as committed.
	 */
	@Test
	public void testCreateFileCommitted() throws Exception {
		final VFile vFile = TestUtil.createVFile("./data/lautreamont.txt", AbstractFileStoreManagerTest.class);
		try (final VTransactionWritable transaction = transactionManager.createCurrentTransaction()) {
			fileStoreManager.create(new FileInfoS3(vFile));
			transaction.commit();
		}
		final List<Item> items = listObjects();
		Assertions.assertEquals(1, items.size());
		Assertions.assertEquals(vFile.getLength(), items.get(0).size());
		final Map<String, String> tags = getS3Client().getObjectTags(GetObjectTagsArgs.builder()
				.bucket(bucketName)
				.object(items.get(0).objectName())
				.build())
				.get();
		Assertions.assertEquals(Map.of("state", "commited"), tags);
	}

	/**
	 * A file created in a transaction not committed is removed from the bucket.
	 */
	@Test
	public void testCreateFileNotCommitted() throws Exception {
		final VFile vFile = TestUtil.createVFile("./data/lautreamont.txt", AbstractFileStoreManagerTest.class);
		try (final VTransactionWritable transaction = transactionManager.createCurrentTransaction()) {
			fileStoreManager.create(new FileInfoS3(vFile));
			Assertions.assertEquals(1, listObjects().size());
		}
		Assertions.assertTrue(listObjects().isEmpty());
	}

	/**
	 * A file deleted is removed from the bucket.
	 */
	@Test
	public void testDeleteFileObject() throws Exception {
		final VFile vFile = TestUtil.createVFile("./data/lautreamont.txt", AbstractFileStoreManagerTest.class);
		final FileInfo createdFileInfo;
		try (final VTransactionWritable transaction = transactionManager.createCurrentTransaction()) {
			createdFileInfo = fileStoreManager.create(new FileInfoS3(vFile));
			transaction.commit();
		}
		Assertions.assertEquals(1, listObjects().size());
		try (final VTransactionWritable transaction = transactionManager.createCurrentTransaction()) {
			fileStoreManager.delete(createdFileInfo.getURI());
			transaction.commit();
		}
		Assertions.assertTrue(listObjects().isEmpty());
	}

	private List<Item> listObjects() throws Exception {
		final List<Item> items = new ArrayList<>();
		for (final Result<Item> result : getS3Client().listObjects(ListObjectsArgs.builder().bucket(bucketName).recursive(true).build())) {
			items.add(result.get());
		}
		return items;
	}

	private MinioClient getS3Client() {
		return s3Connector.getClient();
	}

}
