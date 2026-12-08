import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const root = fileURLToPath(new URL('../', import.meta.url));
// Capture the resolved service configuration privately so JDBC and Redis use the same password and ports as Compose.
const config = spawnSync('docker', ['compose', 'config', '--format', 'json', 'postgres', 'redis'], {
  cwd: root,
  encoding: 'utf8',
});
if (config.status !== 0) {
  const missingPassword = config.stderr?.includes('Set SPRING_DATASOURCE_PASSWORD');
  console.error(missingPassword
    ? 'Set SPRING_DATASOURCE_PASSWORD in the project root .env. For an existing volume, use its current password.'
    : 'Could not read the local PostgreSQL Compose configuration. Check Docker Compose, compose.yaml and the root .env.');
  process.exit(1);
}

const { postgres, redis } = JSON.parse(config.stdout).services;
const port = postgres.ports.find(({ target }) => target === 5432).published;
const redisPort = redis.ports.find(({ target }) => target === 6379).published;
const env = {
  ...process.env,
  SPRING_DATASOURCE_URL: process.env.SPRING_DATASOURCE_URL ?? `jdbc:postgresql://127.0.0.1:${port}/quantpilot`,
  SPRING_DATASOURCE_USERNAME: process.env.SPRING_DATASOURCE_USERNAME ?? postgres.environment.POSTGRES_USER,
  SPRING_DATASOURCE_PASSWORD: postgres.environment.POSTGRES_PASSWORD,
  SPRING_DATA_REDIS_HOST: process.env.SPRING_DATA_REDIS_HOST ?? '127.0.0.1',
  SPRING_DATA_REDIS_PORT: process.env.SPRING_DATA_REDIS_PORT ?? String(redisPort),
};
const args = ['bootRun', '--args=--spring.profiles.active=postgres'];
const windows = process.platform === 'win32';
const result = spawnSync(windows ? 'cmd.exe' : './gradlew', windows ? ['/d', '/c', 'gradlew.bat', ...args] : args, {
  cwd: fileURLToPath(new URL('../backend/', import.meta.url)),
  env,
  stdio: 'inherit',
});
if (result.error) {
  console.error('Could not start Gradle Wrapper. Check the local JDK and Gradle Wrapper setup.');
}
process.exitCode = result.status ?? 1;
