@echo off
setlocal
set ROOT_DIR=%~dp0..
set BACKEND_DIR=%ROOT_DIR%\bolt-agent-backend

cd /d "%BACKEND_DIR%" || exit /b 1
call mvn -q -DskipTests compile || exit /b 1
call mvn -q -Dtest=ChatControllerTest,ChatApiMapperTest,DefaultChatApplicationServiceTest,DefaultChatPersistenceOrchestratorTest,MyBatisChatRunRepositoryTest,MyBatisChatMessageRepositoryTest,MyBatisChatRunUsageRepositoryTest,MyBatisChatConversationRepositoryTest,BoltContractStreamSerializerTest,GlobalExceptionHandlerTest test || exit /b 1

cd /d "%ROOT_DIR%" || exit /b 1
git diff --check || exit /b 1
