# Expense demo fixture

Two development apps for the expense demo. They hold no account and no real money.

| App | Package | Content |
| --- | --- | --- |
| Mercury | `app.alamos.expense.mercury` | Five transactions of the last seven days, one detail screen for each, an attach picker with four pictures, and a report button that the run never presses. |
| Photos | `app.alamos.expense.photos` | The four receipt pictures, `IMG_1.jpg` to `IMG_4.jpg`. |

The fifth transaction has no picture. The list row of a transaction shows one amount and one date, so `read_rows` reads it.
Each picture draws its receipt text, so local OCR reads the total and the day.

Build and install both apps on a running guest:

```sh
FIXTURE_KEY=<testkey.pk8> FIXTURE_CERT=<testkey.x509.pem> \
  tools/alamos/fixtures/expense/build.sh <adb serial>
```

`plan.json` holds one cloud graph with `v: 1` for this fixture. Each app gets its own screen. Mercury reads the transactions while Photos reads the pictures. The `match` step joins both results.
Selecting a picture attaches it. Mark expensed changes the transaction. Both steps declare reversible writes. Mercury offers Remove receipt and Undo expense on the detail screen. The plan never selects Submit report. The host tests also read the previous sequential device format. They check the labels against the screens that the fixture apps report.

Send the request text with the external request of a userdebug build, or type it in the Alamos chat:

> Take care of all of my transactions in Mercury from this week's work trip oh and I forgot my company card a few times so I have a few receipts in my photos that you'll need to expense as well.
