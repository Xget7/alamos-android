include vendor/alamos/config/version.mk

PRODUCT_PACKAGES += \
    AlamosAgent \
    AlamosContextualSearchOverlay \
    AlamosReceiptOcr \
    AlamosCalendar \
    AlamosDevice \
    AlamosKeyboard \
    AlamosMail \
    AlamosNotes \
    com.android.extensions.computercontrol

PRODUCT_PACKAGE_OVERLAYS += vendor/alamos/overlay
PRODUCT_ENFORCE_RRO_EXCLUDED_OVERLAYS += vendor/alamos/overlay/frameworks/base/packages/overlays/NavigationBarModeGesturalOverlay

SYSTEM_EXT_PRIVATE_SEPOLICY_DIRS += vendor/alamos/sepolicy/private
