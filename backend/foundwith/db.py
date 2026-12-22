"""Database access. The app talks to a tiny interface so the tests can run the same SQL against a
throwaway Postgres without a network-installed driver; production uses an asyncpg pool."""

from __future__ import annotations

import logging
import time
from collections.abc import AsyncIterator, Mapping, Sequence
from contextlib import AbstractAsyncContextManager, asynccontextmanager, suppress
from typing import Any, Protocol

from .config import Settings

log = logging.getLogger("foundwith.db")

Row = Mapping[str, Any]


class Conn(Protocol):
    """The subset of asyncpg.Connection the app uses. SQL uses $1-style parameters."""

    async def fetch(self, sql: str, *args: Any) -> Sequence[Row]: ...
    async def fetchrow(self, sql: str, *args: Any) -> Row | None: ...
    async def fetchval(self, sql: str, *args: Any) -> Any: ...
    async def execute(self, sql: str, *args: Any) -> str: ...
    def transaction(self) -> AbstractAsyncContextManager[Any]: ...


class Database(Protocol):
    def acquire(self) -> AbstractAsyncContextManager[Conn]: ...
    async def close(self) -> None: ...


CHECK_IDLE_S = 1.0          # a connection unused for longer than this is checked before use
CHECK_TIMEOUT_S = 2.0       # no answer to the check in this time: the connection is dead
CHECK_ATTEMPTS = 3          # after this many dead connections in a row the database itself is in trouble


class AsyncpgDatabase:
    """Connection pool for Cloud SQL. With DB_HOST=/cloudsql/<instance> asyncpg uses the Unix
    socket that Cloud Run mounts, so traffic never leaves Google's network and needs no IP allowlist."""

    def __init__(self, pool: Any, acquire_timeout_s: float = 5.0) -> None:
        self._pool = pool
        self._acquire_timeout_s = acquire_timeout_s
        self._used_at: dict[int, float] = {}     # Postgres process id -> when its connection was last given back

    @classmethod
    async def connect(cls, settings: Settings, *, application_name: str = "found-with-api",
                      pool_size: int | None = None, statement_timeout_ms: int = 10_000) -> AsyncpgDatabase:
        import asyncpg  # imported here so tests and tooling don't need the driver installed

        pool = await asyncpg.create_pool(
            host=settings.db_host,
            port=settings.db_port,
            database=settings.db_name,
            user=settings.db_user,
            password=settings.db_password or None,
            min_size=1,
            max_size=pool_size or settings.db_pool_size,
            timeout=10,                 # connecting
            command_timeout=15,         # any single statement, measured by the client
            max_inactive_connection_lifetime=300,
            server_settings={
                "application_name": application_name,
                # Enforced by Postgres itself, so a runaway query is stopped even if the client
                # has gone away. Lookups take milliseconds; a full sync of 10,000 numbers about a second.
                "statement_timeout": str(statement_timeout_ms),
                "idle_in_transaction_session_timeout": "15000",
                "lock_timeout": "5000",
            },
        )
        return cls(pool, settings.db_acquire_timeout_s)

    @asynccontextmanager
    async def acquire(self) -> AsyncIterator[Conn]:
        conn, pid = await self._working_connection()
        try:
            yield conn
        finally:
            if len(self._used_at) > 200:         # connections long gone; forgetting them only costs a check
                self._used_at.clear()
            self._used_at[pid] = time.time()
            # A connection that broke while in use is thrown away here. asyncpg's own release can leave
            # it holding its place in the pool for good, and after enough of those no request gets one.
            with suppress(Exception):            # (raises when asyncpg has already let go of it)
                if conn.is_closed():
                    conn.terminate()
            await self._pool.release(conn)

    async def _working_connection(self) -> tuple[Any, int]:
        """A connection that is known to work. Cloud Run pauses the server between requests, so it
        doesn't notice when the database drops an idle connection, and the next request's first
        statement failed on it (13, 14 and 16 Dec 2026: "connection was closed in the middle of
        operation"). A connection that sat idle is asked one tiny question first; a dead one is
        thrown away and another taken. Nothing of the request has run yet, so nothing runs twice."""
        for attempt in range(1, CHECK_ATTEMPTS + 1):
            # When every connection is busy, wait a few seconds and then fail with a timeout
            # (the API answers 503) rather than queueing requests until Cloud Run cuts them off.
            conn = await self._pool.acquire(timeout=self._acquire_timeout_s)
            try:
                pid = conn.get_server_pid()
                # The wall clock: it also counts time in which the whole server was suspended.
                if time.time() - self._used_at.get(pid, float("-inf")) > CHECK_IDLE_S:
                    await conn.fetchval("SELECT 1", timeout=CHECK_TIMEOUT_S)
                return conn, pid
            except BaseException as exc:
                # Drop it for good: a connection that didn't answer must not go back for someone else.
                with suppress(Exception):        # asyncpg may already have let go of a closed one
                    conn.terminate()
                await self._pool.release(conn)
                if attempt == CHECK_ATTEMPTS or not isinstance(exc, Exception):
                    raise
                log.info("replaced a dropped database connection", extra={"event": "db_reconnected"})
        raise AssertionError("unreachable")

    async def close(self) -> None:
        await self._pool.close()
