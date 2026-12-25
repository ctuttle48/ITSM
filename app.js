const h = React.createElement;
const paths = {
  search: "M17 10a7 7 0 1 1-14 0 7 7 0 0 1 14 0ZM15 15l6 6",
  arrow: "M4 12h16m-7-7 7 7-7 7",
  issue: "M12 3 1.8 20h20.4L12 3Zm0 6v4m0 3v.3",
  access: "M5 10h14v11H5zM8 10V7a4 4 0 0 1 8 0v3m-4 5v2",
  device: "M4 4h16v13H4zM2 20h20M9 8h6m-3-3v6",
  down: "M6 9l6 6 6-6",
  book: "M12 6Q7 3 2 5v14q5-2 10 1 5-3 10-1V5q-5-2-10 1v14"
};
function icon(name) {
  return h("svg", {viewBox:"0 0 24 24", width:24, height:24, fill:"none",
    stroke:"currentColor", strokeWidth:1.8, strokeLinecap:"round",
    strokeLinejoin:"round", "aria-hidden":true}, h("path",{d:paths[name]}));
}

const services = [
  ["issue","Report an issue","Get help with something that stopped working.",
   "Note the affected application, when the issue started and how it affects your work. Contact your internal service desk through your approved support channel."],
  ["access","Request access","Find out how to get access to apps and shared folders.",
   "Identify the application or folder, the access level you need and the business reason. Ask your manager to confirm approval before contacting IT."],
  ["device","Hardware & software","Plan a device replacement or software installation.",
   "Check your approved software catalog first. For new equipment or licensed software, prepare the item name, business need and required date for your IT team."]
];
const guides = [
  ["How do I reset my password?","Use the password reset option on your organization's official sign-in screen. If you are locked out, contact your internal help desk. Never share a password or verification code."],
  ["How do I connect to the VPN?","Confirm that your internet connection works, then open the VPN client on your managed device. Select the company profile and sign in. Only approve a prompt you initiated."],
  ["How do I report a suspicious email?","Leave links and attachments unopened. Use the report phishing option in your email client or contact your security team through a trusted channel."],
  ["What should I do if my monitor is blank?","Check power and cable connections, then select the correct display input. On Windows, press Windows + P and choose Extend to use a second screen."]
];

function App() {
  const [query, setQuery] = React.useState("");
  const dialog = React.useRef(null);
  const [selected, select] = React.useState(null);
  const match = row => row.join(" ").toLowerCase().includes(query.trim().toLowerCase());
  const cards = services.filter(match);
  const articles = guides.filter(match);
  return h(React.Fragment, null,
    h("header",null,h("div",{className:"wrap bar"},
      h("img",{src:"./emprise.svg",alt:"Emprise Bank"}),
      h("strong",null,"IT Service Center"),
      h("nav",null,h("a",{href:"#services"},"Services"),h("a",{href:"#guides"},"Knowledge base")),
      h("small",null,"Demo"))),
    h("main",null,
      h("div",{className:"hero"},h("div",{className:"wrap"},
        h("h1",null,"How can we help",h("span",null,"?")),
        h("label",null,icon("search"),h("input",{type:"search",placeholder:"Search services and help articles",
          "aria-label":"Search services and help articles",value:query,onChange:e=>setQuery(e.target.value)})))),
      h("div",{className:"wrap content"},
        !cards.length && !articles.length && h("p",{role:"status"},"No matches. Try VPN, access or hardware. ",h("button",{onClick:()=>setQuery("")},"Clear search")),
        h("section",{id:"services",hidden:!cards.length},
          h("h2",null,"IT services"),
          h("div",{className:"grid"},cards.map(item=>h("button",{className:"card",key:item[0],onClick:()=>{
            select(item); dialog.current.showModal();
          }},h("span",null,icon(item[0])),icon("arrow"),h("b",null,item[1]),item[2])))),
        h("section",{id:"guides",hidden:!articles.length},
          h("h2",null,"Knowledge base"),
          articles.map(([title,body])=>h("details",{key:title},
            h("summary",null,icon("book"),title,icon("down")),h("p",null,body)))))),
    h("dialog",{ref:dialog,"aria-labelledby":"title"},
      h("h2",{id:"title"},selected?.[1]),h("p",null,selected?.[3]),
      h("p",null,"This demo does not submit tickets."),
      h("button",{onClick:()=>dialog.current.close()},"Close")),
    h("footer",null,"IT Service Center demo · For illustration only")
  );
}
ReactDOM.createRoot(document.getElementById("root")).render(h(App));
