PRODUCT_MAKEFILES := \
    $(LOCAL_DIR)/products/alamos_sdk_phone64_arm64.mk \
    $(LOCAL_DIR)/products/alamos_sdk_phone64_x86_64.mk \
    $(LOCAL_DIR)/products/alamos_gsi_arm64.mk

COMMON_LUNCH_CHOICES := \
    alamos_sdk_phone64_arm64-cur-userdebug \
    alamos_sdk_phone64_x86_64-cur-userdebug \
    alamos_gsi_arm64-cur-userdebug
