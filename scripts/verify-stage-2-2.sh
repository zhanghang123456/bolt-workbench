#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BACKEND_DIR="$ROOT_DIR/bolt-agent-backend"

cd "$BACKEND_DIR"

mvn -q -DskipTests compile
mvn -q -Dtest=ChatControllerTest,ChatApiMapperTest,DefaultChatApplicationServiceTest,DefaultChatPersistenceOrchestratorTest,MyBatisChatRunRepositoryTest,MyBatisChatMessageRepositoryTest,MyBatisChatRunUsageRepositoryTest,MyBatisChatConversationRepositoryTest,BoltContractStreamSerializerTest,GlobalExceptionHandlerTest test

cd "$ROOT_DIR"
git diff --check
