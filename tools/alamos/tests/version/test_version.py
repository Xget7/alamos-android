import pathlib
import subprocess
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[4]
VERSION_FILE = ROOT / "os/vendor/alamos/config/version.mk"
DRIVER = "include {file}\n$(info $(ALAMOS_VERSION))\n$(info $(PRODUCT_PRODUCT_PROPERTIES))\nall: ;\n"
RELEASE_DATE = "ALAMOS_RELEASE_DATE"


def evaluate(product, release_date=None):
    command = ["make", "--no-print-directory", "-f", "-", f"TARGET_PRODUCT={product}"]
    if release_date is not None:
        command.append(f"{RELEASE_DATE}={release_date}")
    result = subprocess.run(command, input=DRIVER.format(file=VERSION_FILE), capture_output=True, text=True,
                            check=True)
    version, properties = result.stdout.splitlines()[:2]
    return version, dict(item.split("=", 1) for item in properties.split())


class VersionTest(unittest.TestCase):
    def test_a_development_build_of_the_phone_has_no_date(self):
        version, properties = evaluate("lineage_cepheus")
        self.assertEqual(version, "0.1-DEV-cepheus")
        self.assertEqual(properties, {
            "ro.alamos.version": "0.1-DEV-cepheus",
            "ro.alamos.build.version": "0.1",
            "ro.alamos.releasetype": "DEV",
        })

    def test_a_release_build_has_the_release_date(self):
        version, properties = evaluate("lineage_cepheus", "20261207")
        self.assertEqual(version, "0.1-20261207-RELEASE-cepheus")
        self.assertEqual(properties["ro.alamos.releasetype"], "RELEASE")
        self.assertEqual(properties["ro.alamos.build.version"], "0.1")

    def test_an_empty_release_date_gives_a_development_build(self):
        version, _ = evaluate("lineage_cepheus", "")
        self.assertEqual(version, "0.1-DEV-cepheus")

    def test_an_emulator_product_gives_its_name_without_the_prefix(self):
        version, _ = evaluate("alamos_sdk_phone64_arm64")
        self.assertEqual(version, "0.1-DEV-sdk_phone64_arm64")


if __name__ == "__main__":
    unittest.main()
