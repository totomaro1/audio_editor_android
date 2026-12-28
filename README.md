# 음성편집기 Android (초기 테스트)
새 GitHub 저장소 audio_editor_android에 이 ZIP의 내부 파일을 그대로 올립니다. .github/workflows/build.yml 포함 여부를 확인하세요. Actions > Build audio editor APK > 성공한 실행 > Artifacts > audio-editor-apk 다운로드 후 app-debug.apk 설치.
Android 8 이상. 녹음 폴더 선택 후 M4A 목록을 조회합니다. SAF 단일 커서 조회, 최근 수정일 정렬, 검색, 미리듣기, 전체 파형, 삭제 범위 드래그/경계 조정, 실행 취소/다시 실행, 1.0/1.5배속, AAC 샘플 복사 저장을 지원하도록 구현했습니다. 원본은 수정하지 않습니다. 20MB는 20,000,000 bytes 기준입니다. AAC 프레임 단위 절단이므로 밀리초 단위 정확성은 보장하지 않습니다. AAC 이외 코덱은 저장 오류로 처리합니다.
빌드 및 실기기 검증 전 초기 버전입니다. SAF 조회 속도, 파형, 재생 경계, 저장 파일의 재생/길이/음질을 실제 기기에서 검증해야 합니다. 기존 PC/PWA 및 속도 테스트 프로젝트와 독립입니다.
