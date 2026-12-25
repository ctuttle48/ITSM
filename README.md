# IT Service Center

This is a React and Java demonstration of an IT service desk. Use fictional details only. No one at the bank receives these requests.

## Try it on Windows

1. Double-click **start.cmd**. The browser opens when the local server is ready. Leave the console window open while reviewing.
2. Choose **Try a sample ticket**, then **Create demo ticket**. You can also pick a service and select **Use example**.
3. Choose **Start work**, then **Mark resolved**. Use **Tickets** to find the request by number, filter by status, or reopen it.
4. Search for **VPN** on the home page to find a help article.

The launcher reopens a running preview for this checkout. It tries [port 8080](http://127.0.0.1:8080/) first and selects another port if needed. To stop a preview you started, press Ctrl+C in its console.

## Where tickets go

| Version | Storage |
| --- | --- |
| Local demo | The loopback-only Java server saves files in `.itsm-demo/` for this checkout. These files are ignored by Git. |
| [GitHub Pages](https://ctuttle48.github.io/ITSM/) | React uses the current browser's local storage. Clearing site data removes those tickets. |

The two versions do not sync. Everyone using the same local preview can change its demo tickets. There are no user accounts, staff notifications, or production service desk integrations.

## Running and checking the project

Use a JDK 17 or newer. The launcher can use a portable JDK in `../.tools/jdk*/`, `JAVA_HOME`, or Java on the system path. React is included in `frontend/`. No npm install or build step is needed.

To try the browser-only demo without Java, open `frontend/index.html` in Chrome. Browser storage for local files can vary, so use the Java preview for repeatable local testing.

From the repository root with Java on the path, run `java backend/ServiceCenter.java --open`. Omit `--open` for a headless server. Refresh the page for frontend edits. Restart the server for Java changes.

Run `java tests/PreviewTest.java` to check the assets, input validation, ticket lifecycle and restart behavior in an isolated temporary directory.

See [AGENTS.md](AGENTS.md) for the required preview and approval steps before publishing.
