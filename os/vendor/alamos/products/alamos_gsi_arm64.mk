$(call inherit-product, $(SRC_TARGET_DIR)/product/aosp_arm64.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/gsi_release.mk)

PRODUCT_NAME := alamos_gsi_arm64

include vendor/alamos/products/alamos.mk

PRODUCT_SYSTEM_PROPERTIES += ro.bpf.kver_override=5.10.239
