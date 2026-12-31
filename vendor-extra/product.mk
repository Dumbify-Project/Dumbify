# Dumbify OS: everything we change on top of LineageOS 24.0.
#
# LineageOS loads this file from vendor/lineage/config/common.mk.
# The manifest places this folder at vendor/extra in the build tree.

# Name. The build's own name, and root over USB (WITH_SU), are set in scripts/build/build.sh, because LineageOS
# decides those two before it reads this file.
PRODUCT_PRODUCT_PROPERTIES += \
    ro.dumbify.version=0.1 \
    ro.dumbify.lineage=24.0

# Home screen. Launcher3 stays installed because Android's recent apps screen lives inside it.
# DumbifySystem makes the launcher the home app once, when setup finishes. After that the choice is the owner's.
PRODUCT_PACKAGES += DumbifyLauncher
PRODUCT_COPY_FILES += \
    vendor/extra/permissions/default-permissions-dumbify.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/default-permissions/default-permissions-dumbify.xml \
    vendor/extra/permissions/privapp-permissions-dumbify.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/permissions/privapp-permissions-dumbify.xml \
    vendor/extra/permissions/dumbify-component-overrides.xml:$(TARGET_COPY_OUT_PRODUCT)/etc/sysconfig/dumbify-component-overrides.xml

# Settings, Dumbify: the switches. Also leaves out the apps listed in apps/DumbifySystem/Android.bp.
PRODUCT_PACKAGES += DumbifySystem dumbify-do

# Our own apps in place of Android's. Each names the one it replaces in its Android.bp.
PRODUCT_PACKAGES += DumbifyClock DumbifyCalculator DumbifyCalendar DumbifyContacts DumbifyGallery DumbifyCamera DumbifyFiles DumbifyStore DumbifyMusic DumbifyNotes DumbifyReminders DumbifyTorrents

# Default settings and names, as overlays
PRODUCT_PACKAGES += \
    DumbifyFirstBootOverlay \
    DumbifyFrameworkOverlay \
    DumbifyLineageOverlay \
    DumbifyLineageSettingsOverlay \
    DumbifyNetworkOverlay \
    DumbifySettingsDefaultsOverlay \
    DumbifySetupWizardOverlay \
    DumbifySystemUIOverlay

# Blocked domains
PRODUCT_PACKAGES += dumbify-hosts
PRODUCT_COPY_FILES += \
    $(call find-copy-subdir-files,*.txt,vendor/extra/blocklists,$(TARGET_COPY_OUT_PRODUCT)/etc/dumbify/blocklists)
PRODUCT_PRODUCT_PROPERTIES += \
    persist.dumbify.block.ads?=1 \
    persist.dumbify.block.social?=0
PRODUCT_PRIVATE_SEPOLICY_DIRS += vendor/extra/sepolicy

# Boot animation: bootanimation/make.py draws it
TARGET_BOOTANIMATION := vendor/extra/bootanimation/bootanimation.zip
