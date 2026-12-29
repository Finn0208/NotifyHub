package com.notifyhub;

import java.io.IOException;

import com.github.dockerjava.api.command.InspectContainerResponse;
import org.testcontainers.mssqlserver.MSSQLServerContainer;
import org.testcontainers.utility.MountableFile;

/**
 * 以 compose 相同的映像檔與 init.sql 啟動 SQL Server，讓測試與開發環境的資料庫設定一致。
 * SQL Server 很耗記憶體，所以所有測試共用一個容器，結束後由 Testcontainers 清除。
 */
class SqlServerTestContainer extends MSSQLServerContainer {

	static final SqlServerTestContainer SHARED = new SqlServerTestContainer();

	private SqlServerTestContainer() {
		super("mcr.microsoft.com/mssql/server:2022-CU28-GDR1-ubuntu-22.04");
		acceptLicense();
		withCopyFileToContainer(MountableFile.forHostPath("docker/mssql/init.sql", 0644), "/init.sql");
	}

	@Override
	protected void containerIsStarted(InspectContainerResponse containerInfo) {
		super.containerIsStarted(containerInfo);
		sqlcmd("-i", "/init.sql");
	}

	void createDatabase(String name) {
		sqlcmd("-Q", "CREATE DATABASE " + name);
	}

	String jdbcUrl(String database) {
		return getJdbcUrl() + ";databaseName=" + database;
	}

	private void sqlcmd(String option, String value) {
		try {
			ExecResult result = execInContainer("/opt/mssql-tools18/bin/sqlcmd", "-C", "-S", "localhost", "-U",
					getUsername(), "-P", getPassword(), "-b", option, value);
			if (result.getExitCode() != 0) {
				throw new IllegalStateException("sqlcmd failed: " + result.getStdout() + result.getStderr());
			}
		}
		catch (IOException ex) {
			throw new IllegalStateException("Could not run sqlcmd", ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while running sqlcmd", ex);
		}
	}

}
