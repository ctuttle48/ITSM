const h = React.createElement;

function App() {
  const [message, setMessage] = React.useState("");
  const [failed, setFailed] = React.useState(false);

  async function greet() {
    setFailed(false);
    try {
      const response = await fetch("/api/hello");
      if (!response.ok) throw new Error();
      setMessage((await response.json()).message);
    } catch {
      setFailed(true);
    }
  }

  React.useEffect(() => { greet(); }, []);

  return h("section", null,
    h("div", { className: "sun", "aria-hidden": true }, h("i")),
    h("h1", { "aria-live": "polite" }, failed ? "Server offline" : message || "Loading..."),
    failed ? h("button", { onClick: greet }, "Try again") :
      h("p", null, "React + Java")
  );
}

ReactDOM.createRoot(document.getElementById("root")).render(h(App));
