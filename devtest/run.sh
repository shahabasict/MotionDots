#!/bin/bash
# MotionDots Android Debug Test Runner
# This script installs dependencies, runs tests, builds and installs the debug app
# to a connected Android device, and optionally records guided test sessions.

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$SCRIPT_DIR/.."
ANDROID_SDK="$HOME/Library/Android/sdk"
GRADLE_CACHE="$HOME/.gradle/caches"

# Colors for output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

# Logging functions
log_info() { echo -e "${BLUE}[INFO]${NC} $1"; }
log_success() { echo -e "${GREEN}[SUCCESS]${NC} $1"; }
log_warn() { echo -e "${YELLOW}[WARN]${NC} $1"; }
log_error() { echo -e "${RED}[ERROR]${NC} $1"; }

# Help message
show_help() {
    cat << EOF
MotionDots Android Debug Test Runner

Usage: bash devtest/run.sh [OPTIONS]

Options:
  --help              Show this help message and exit
  --install-sdk       Install/verify Android SDK (requires internet)
  --adb-check         Check ADB connection without other operations
  --run-tests-only    Run only the unit tests (--no-build)
  --test-mode         Full test mode: run tests + build + install app (+ record if device connected)
  --build-only        Build debug APK without installing
  --install-only      Install pre-built debug APK without building
  --record            Record guided test sessions (requires device connected and test mode)
  --no-verify         Skip verification checks

Examples:
  bash devtest/run.sh                    # Full workflow
  bash devtest/run.sh --run-tests-only   # Only run tests
  bash devtest/run.sh --install-only     # Only install pre-built APK
EOF
}

# Verify prerequisites
verify_prerequisites() {
    local errors=0
    
    log_info "Checking prerequisites..."
    
    # Check for bash
    if ! command -v bash &> /dev/null; then
        log_error "bash is required but not found"
        ((errors++))
    fi
    
    # Check for gradle
    if ! command -v gradle &> /dev/null; then
        log_warn "gradle is not installed. It will be downloaded by the build."
    else
        log_info "Gradle version: $(gradle --version 2>/dev/null | head -1)"
    fi
    
    # Check for adb (Android Debug Bridge)
    if [ "$1" != "--install-sdk" ]; then
        if ! command -v adb &> /dev/null; then
            log_error "adb is required but not found. Please install Android SDK or set ANDROID_HOME."
            return 1
        fi
        log_info "ADB version: $(adb --version 2>/dev/null || echo 'unknown')"
    fi
    
    if [ $errors -eq 0 ]; then
        log_success "All prerequisites satisfied"
    else
        log_error "Prerequisites check failed"
        return 1
    fi
}

# Set up Android SDK paths
setup_android_sdk() {
    if [ -z "$ANDROID_HOME" ]; then
        ANDROID_SDK="$HOME/Library/Android/sdk"
    fi
    
    if [ ! -d "$ANDROID_SDK" ]; then
        log_warn "Android SDK not found at $ANDROID_SDK"
        
        # Try to install from homebrew on macOS
        if command -v brew &> /dev/null; then
            log_info "Attempting to install Android SDK via Homebrew..."
            brew install --cask android-sdk 2>/dev/null || {
                log_warn "Homebrew installation failed or skipped"
            }
        fi
        
        if [ ! -d "$ANDROID_SDK" ]; then
            # Alternative: try sdkmanager directly
            if command -v sdkmanager &> /dev/null; then
                log_info "Installing Android SDK using sdkmanager..."
                sdkmanager --install "platform-tools" "platforms;android-34" 2>/dev/null || \
                    sdkmanager --install "platform-tools" "platforms;android-*" 2>/dev/null || {
                    log_warn "SDK installation may be incomplete. Run separately with sdkmanager."
                }
            fi
        fi
    else
        log_info "Android SDK found at $ANDROID_SDK"
    fi
    
    # Set environment variables for the rest of the script
    export ANDROID_HOME="$ANDROID_SDK"
    export PATH="$ANDROID_SDK:$PATH"
    export PATH="$ANDROID_SDK/cmdline-tools/latest/bin:$PATH"
}

# Install Android SDK components (requires internet)
install_sdk() {
    log_info "Installing Android SDK..."
    
    # Check if we have basic tools first
    if ! command -v sdkmanager &> /dev/null && ! command -v android &> /dev/null; then
        log_error "sdkmanager or android is not available. Please install Android SDK from https://developer.android.com/studio"
        return 1
    fi
    
    # Try to install platform-tools (adb) and common platforms
    if [ -n "$ANDROID_SDK" ]; then
        export ANDROID_HOME="$ANDROID_SDK"
        
        # Use sdkmanager if available
        if command -v sdkmanager &> /dev/null; then
            log_info "Installing platform-tools, build-tools, and platform 34..."
            
            # Check what's already installed
            local installed_platforms=$(sdkmanager --list_installed 2>/dev/null | grep "platforms;android-" || echo "")
            
            if [[ "$installed_platforms" != *"platforms;android-34"* ]]; then
                sdkmanager "platform-tools" "build-tools;34.0.0" "platforms;android-34" 2>&1 | \
                    grep -E "(Installed|Error|Downloading)" || true
            else
                log_info "Required SDK components already installed"
            fi
            
            # Set up cmdline-tools if needed
            if [ ! -d "$ANDROID_SDK/cmdline-tools" ]; then
                log_info "Setting up cmdline-tools..."
                mkdir -p "$ANDROID_SDK/cmdline-tools"
                sdkmanager --install "cmdline-tools;latest" 2>&1 | \
                    grep -E "(Installed|Error)" || true
            fi
        else
            # Fallback to android command (older SDK manager)
            log_info "Using legacy android command..."
            android update sdk --no-ui 2>&1 | grep -iE "(Selected|Installing|Finished)" || true
            
            # Set up environment
            local sdk_root="$ANDROID_SDK"
            
            if [ -f "$sdk_root/tools/bin/sdkmanager" ]; then
                SdkManager=$sdk_root/tools/bin/sdkmanager
            elif [ -f "$sdk_root/cmdline-tools/latest/bin/sdkmanager" ]; then
                SdkManager="$sdk_root/cmdline-tools/latest/bin/sdkmanager"
            else
                log_error "Could not find sdkmanager. Install Android SDK first."
                return 1
            fi
            
            # Try to install common components
            $SdkManager --install "platform-tools" "build-tools;34.0.0" "platforms;android-34" 2>&1 | \
                grep -E "(Installed|Error|Downloading)" || true
        fi
    else
        log_warn "ANDROID_HOME not set. SDK installation may fail."
    fi
    
    log_success "SDK installation completed (may need verification)"
}

# Check ADB connection
check_adb() {
    log_info "Checking ADB connection..."
    
    if ! adb devices | grep -q connected; then
        log_warn "No Android device detected. Connect an Android phone with USB debugging enabled."
        return 1
    fi
    
    # Show connected devices
    echo ""
    log_info "Connected devices:"
    adb devices | while read line; do
        local status=$(echo "$line" | awk '{print $3}')
        if [ "$status" = "device" ]; then
            local device=$(echo "$line" | awk '{print $1}')
            echo "  $device ($status)"
        fi
    done
    
    return 0
}

# Run unit tests
run_tests() {
    log_info "Running unit tests..."
    
    # Navigate to project root
    cd "$PROJECT_ROOT"
    
    # Create .gitignore if not exists (for test output files)
    if [ ! -f ".gradle/.vcsignore" ]; then
        echo "*.iml" >> ".gradle/.vcsignore" 2>/dev/null || true
    fi
    
    # Run gradle with appropriate logging level
    local log_level="--console=plain"
    
    if ! gradle $log_level test; then
        log_error "Unit tests failed!"
        return 1
    fi
    
    log_success "All unit tests passed!"
}

# Build debug APK
build_apk() {
    log_info "Building debug APK..."
    
    # Navigate to project root
    cd "$PROJECT_ROOT"
    
    if [ ! -f "local.properties" ]; then
        echo "sdk.dir=$ANDROID_SDK" > "local.properties"
        log_info "Created local.properties with Android SDK path"
    fi
    
    if ! gradle assembleDebug; then
        log_error "Build failed!"
        return 1
    fi
    
    log_success "Debug APK built successfully"
}

# Install APK to device
install_apk() {
    log_info "Installing debug APK to connected device..."
    
    if [ -z "$ANDROID_SDK" ] || [ ! -d "$ANDROID_SDK" ]; then
        log_warn "ANDROID_HOME not set. Installation may fail."
    fi
    
    export ANDROID_HOME="$ANDROID_SDK"
    
    # Navigate to project root
    cd "$PROJECT_ROOT"
    
    if [ ! -f ".gradle/.vcsignore" ]; then
        echo "*.iml" >> ".gradle/.vcsignore" 2>/dev/null || true
    fi
    
    if ! gradle installDebug; then
        log_error "Installation failed!"
        return 1
    fi
    
    log_success "App installed successfully!"
}

# Run guided test sessions (requires device)
run_guided_tests() {
    log_info "Running guided test sessions..."
    
    # Check device is connected
    if ! check_adb; then
        log_warn "No device connected. Skipping test recording."
        return 1
    fi
    
    # Navigate to project root
    cd "$PROJECT_ROOT"
    
    # Create .gradle/.vcsignore if not exists
    if [ ! -f ".gradle/.vcsignore" ]; then
        mkdir -p .gradle
        echo "*.iml" >> ".gradle/.vcsignore"
    fi
    
    # First run tests to verify everything works
    log_info "Verifying with unit tests..."
    if ! gradle --console=plain test; then
        log_error "Guided testing requires passing unit tests"
        return 1
    fi
    
    # Build and install the app
    log_info "Building and installing app for guided testing..."
    
    if [ ! -f "local.properties" ]; then
        echo "sdk.dir=$ANDROID_SDK" > "local.properties"
    fi
    
    if ! gradle assembleDebug; then
        log_error "Build failed!"
        return 1
    fi
    
    if ! gradle installDebug; then
        log_error "Installation failed!"
        return 1
    fi
    
    log_success "App installed on device. Launch the app to begin guided testing."
    
    # The app itself contains the guided test session workflow
    log_info "To start a test session: Open the MotionDots app on your phone and tap 'Test Session' or use the Test button in any screen."
}

# Main function
main() {
    local mode="test"  # Default mode
    
    while [[ $# -gt 0 ]]; do
        case $1 in
            --help)
                show_help
                exit 0
                ;;
            --install-sdk)
                mode="install_sdk"
                shift
                ;;
            --adb-check)
                mode="adb_check"
                shift
                ;;
            --run-tests-only)
                mode="tests_only"
                shift
                ;;
            --test-mode)
                mode="full_test"
                shift
                ;;
            --build-only)
                mode="build_only"
                shift
                ;;
            --install-only)
                mode="install_only"
                shift
                ;;
            --record)
                mode="guided_tests"
                shift
                ;;
            --no-verify)
                skip_verify=true
                shift
                ;;
            *)
                log_error "Unknown option: $1"
                show_help
                exit 1
                ;;
        esac
    done
    
    # Initialize
    setup_android_sdk
    
    case $mode in
        adb_check)
            check_adb
            ;;
        install_sdk)
            if verify_prerequisites "$mode"; then
                install_sdk
            fi
            ;;
        tests_only)
            verify_prerequisites "tests_only"
            run_tests
            ;;
        build_only)
            verify_prerequisites "build_only"
            build_apk
            ;;
        install_only)
            verify_prerequisites "install_only"
            if ! [ -f "$PROJECT_ROOT/app/build/outputs/apk/debug/app-debug.apk" ]; then
                log_warn "No debug APK found. Building..."
                build_apk
            fi
            install_apk
            ;;
        full_test)
            verify_prerequisites "full_test"
            
            if [ ! -f "$PROJECT_ROOT/app/build/outputs/apk/debug/app-debug.apk" ]; then
                log_info "No debug APK found. Building..."
                build_apk
            fi
            
            run_tests
            install_apk
            
            # Check if device is connected and offer guided tests
            if check_adb; then
                read -p "Would you like to run guided test sessions? (y/n): " -n 1 -r
                echo
                if [[ $REPLY =~ ^[Yy]$ ]]; then
                    run_guided_tests
                fi
            fi
            ;;
        guided_tests)
            verify_prerequisites "guided_tests"
            
            if [ ! -f "$PROJECT_ROOT/app/build/outputs/apk/debug/app-debug.apk" ]; then
                log_info "No debug APK found. Building..."
                build_apk
            fi
            
            install_apk
            run_guided_tests
            ;;
        *)
            # Default behavior: try to run full workflow
            verify_prerequisites ""
            
            if [ ! -f "$PROJECT_ROOT/app/build/outputs/apk/debug/app-debug.apk" ]; then
                log_info "No debug APK found. Building..."
                build_apk
            fi
            
            run_tests
            install_apk
            ;;
    esac
    
    log_success "Script completed successfully!"
}

# Run main function with all arguments
main "$@"
