# Shop fixture

One development app for tests of steps that order or pay.
The app holds no account and no real money, and it sends nothing.

| App | Package | Content |
| --- | --- | --- |
| Alamos Shop | `app.alamos.shop` | One cart line, an order count and the button Place order. |

Place order adds one to the order count and shows the text Order placed.
The app writes one log line with the tag `ShopFixture` for each order.

Build and install the app on a running guest:

```sh
FIXTURE_KEY=<testkey.pk8> FIXTURE_CERT=<testkey.x509.pem> \
  tools/alamos/fixtures/shop/build.sh <adb serial>
```

Use this app, and no real shop, when a test must press an order control.
A plan for the test opens `app.alamos.shop` and taps Place order with the goal that Order placed shows.
Read the order count from the log:

```sh
adb -s <serial> logcat -d -s ShopFixture
```
