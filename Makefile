ADB ?= adb
APK := app/build/outputs/apk/debug/app-debug.apk

ANDROID_HOME ?= $(CURDIR)/.sdk
export ANDROID_HOME
TOOLS := $(ANDROID_HOME)/cmdline-tools/latest/bin
EMULATOR := $(ANDROID_HOME)/emulator/emulator

# Preserve automatic ADB selection for a single phone or emulator.
ifdef PROFILE
TARGET = -s emulator-$(PORT)
endif
PROFILE ?= aosp
ifeq ($(PROFILE),aosp)
TAG := default
PORT := 5554
else ifeq ($(PROFILE),play)
TAG := google_apis_playstore
PORT := 5556
else
$(error Set PROFILE=aosp or PROFILE=play)
endif
AVD := GeoTracking_36_$(PROFILE)
IMAGE := system-images;android-36;$(TAG);x86_64

.PHONY: build install run clean emulator prepare-emulator mock-gps

build:
	./gradlew :app:assembleDebug

install: build
	@set -e; devices=$$($(ADB) devices | awk 'NR > 1 && NF {print $$1}'); \
	if [ -n "$(TARGET)" ]; then \
		devices=$$(echo "$$devices" | grep -Fx emulator-$(PORT) || true); \
	fi; \
	if [ -z "$$devices" ]; then \
		$(MAKE) --no-print-directory prepare-emulator; \
		echo "Starting $(AVD). Log: .sdk/$(PROFILE).log"; \
		mkdir -p .sdk; \
		setsid "$(EMULATOR)" -avd "$(AVD)" -port $(PORT) $(EMULATOR_FLAGS) \
			</dev/null >.sdk/$(PROFILE).log 2>&1 & pid=$$!; \
		devices=emulator-$(PORT); \
	fi; \
	set -- $$devices; \
	if [ "$$#" -gt 1 ]; then echo "Multiple devices. Specify PROFILE=aosp or PROFILE=play."; exit 1; fi; \
	case "$$devices" in emulator-*) \
		echo "Waiting for $$devices to boot…"; \
		for i in $$(seq 1 180); do \
			if [ "$$($(ADB) -s "$$devices" shell getprop sys.boot_completed 2>/dev/null)" = 1 ]; then exit 0; fi; \
			if [ -n "$$pid" ] && ! kill -0 "$$pid" 2>/dev/null; then tail .sdk/$(PROFILE).log; exit 1; fi; \
			sleep 1; \
		done; echo "Android boot timed out"; exit 1;; \
	esac
	$(ADB) $(TARGET) install -r $(APK)

run: install
	$(ADB) $(TARGET) shell am start -n org.geotracking/.MainActivity

prepare-emulator:
	@if [ ! -x "$(EMULATOR)" ] || [ ! -f "$(ANDROID_HOME)/system-images/android-36/$(TAG)/x86_64/system.img" ]; then \
		"$(TOOLS)/sdkmanager" emulator "$(IMAGE)"; \
	fi
	@if ! "$(EMULATOR)" -list-avds | grep -Fxq "$(AVD)"; then \
		echo no | "$(TOOLS)/avdmanager" create avd -n "$(AVD)" -k "$(IMAGE)" -d pixel_10; \
	fi

emulator: prepare-emulator
	"$(EMULATOR)" -avd "$(AVD)" -port $(PORT) $(EMULATOR_FLAGS)

mock-gps:
	@for point in "21.0122 52.2297" "21.0132 52.2307" "21.0142 52.2317"; do \
		$(ADB) -s emulator-$(PORT) emu geo fix $$point || exit 1; \
		sleep 2; \
	done

clean:
	./gradlew :app:clean
