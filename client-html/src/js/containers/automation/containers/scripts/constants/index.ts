import { Binding } from "@api/model";
import EntityService from "../../../../../common/services/EntityService";
import uniqid from "../../../../../common/utils/uniqid";
import { ScriptComponent } from "../../../../../model/scripts";
import EmailTemplateService from "../../email-templates/services/EmailTemplateService";
import PdfService from "../../pdf-reports/services/PdfService";

export const SCRIPT_EDIT_VIEW_FORM_NAME = "ScriptsForm";

export const getScriptComponent = (content): ScriptComponent => ({
  type: "Script",
  id: uniqid(),
  content,
});

export const queryClosureRegexp = new RegExp(
  // "\\n?(def\\s+)?\\w+\\s+=\\s+query\\s+{(\\n+)?(\\s+)?entity\\s+[\"']?\\w+[\"']?(\\s+)?(query\\s+[\"'].*[\"'](\\s+))?(\\n+)?}(\\s+)?\\n{0,2}",
  "\\n?(def\\s+)?(\\w+\\s+)+=\\s+query\\s+{(\\n+)?(\\s+)?entity\\s+[\"']?\\w+[\"']?(\\s+)?(query\\s+[\"'].*[\"'](\\s+))?(\\n+)?}(\\s+)?\\n{0,2}",
  "g",
);

export const messageClosureRegexp = new RegExp(
  "\\s?message\\s+{((?:[^{}]|{[^}]*})*)}\\n{0,2}",
  "g",
);

export const reportClosureRegexp = new RegExp(
  "\\s?file\\s+=\\s+report\\s+{((?:[^{}]|{[^}]*})*)}\\n{0,2}",
  "g",
);

export const closureSplitRegexp = /CLOSURE-\w+-\d+/g;

export const closureBodyRegexp = /{((?:[^{}]|{[^}]*})*)}/;

const getBodyEntries = body => {
  const bodyMatch = body.match(closureBodyRegexp);
  const entries = Array.isArray(bodyMatch) ? bodyMatch[0].match(/(\w+\s?(["'][^'"]*["']|\w+)?\n)+/g) : [];
  return Array.isArray(entries) ? entries : [];
};

export const getQueryTemplate = (entity: string, query: string, queryClosureReturnValue: string) =>
  `\n${queryClosureReturnValue || "records"} = query {
    entity "${entity || ""}"
    query "${query?.replace(new RegExp("\"", "g"), '\\"') || ""}"
  }\n\n`;

export const getQueryComponent = (body: string): ScriptComponent => {
  // const queryClosureReturnValueMatch = body.match(/\s+(.+)\s+=\s+query/g);
  const queryClosureReturnValueMatch = body.match(/(.+)\s+=\s+query/g);
  const entityMatch = body.match(/entity\s+['"](.+)['"]\s/);
  const queryMatch = body.match(/query\s+"(.+)"\s+(context)?/);

  return {
    type: "Query",
    id: uniqid(),
    queryClosureReturnValue: (queryClosureReturnValueMatch && queryClosureReturnValueMatch[0]
      && queryClosureReturnValueMatch[0].replace(/\s+=\s+query/g, "")) || "records",
    entity: entityMatch && entityMatch[1],
    query: queryMatch && queryMatch[1].replace(/\\"/g, '"'),
  };
};

export const getMessageTemplate = (component: ScriptComponent, options: Binding[]) => {
  const variables: Binding[] = component?.templateEntity?.variables || options || [];
  const entries = Object.entries(component);

  // the fields only, one per line: a card read from a saved script also holds its record and attachment, which are
  // written below, so the lines are joined after they are picked, with no empty line left by those (SST-264)
  const parsedString = entries
    .filter(e => !["id", "record", "attachment", "type", "templateEntity"].includes(e[0]))
    .map(e => `${e[0]} ${variables.some(v => v.name === e[1] && ["Object", "Message template"].includes(v.type))
      ? e[1]
      : ( e[0] === 'content' ? `"""${e[1]}"""` : `"${e[1]}"`)}`)
    .join("\n\t\t");

  return `\nmessage {
    ${parsedString}${component.hasOwnProperty("template") && !parsedString.includes("record records") ? "\n\t\trecord records" : ""}
    ${!parsedString.includes("attachment file") ? "attachment file" : ""}
  }\n\n`;
};

export const getMessageComponent = async (body: string): Promise<ScriptComponent> => {
  const result: ScriptComponent = {
    type: "Message",
    id: uniqid(),
  };

  if (!body) {
    result.template = null;
    return result;
  }

  const entries = getBodyEntries(body);

  for (const e of entries) {
    const key = e.match(/\w+/)[0];
    const value = e.replace(/\w+/, "").trim();
    if (!value) break;

    if (key === "template") {
      result.templateEntity = await EntityService.getPlainRecords("EmailTemplate", "id", `keyCode is ${value}`)
      .then(r => {
        if (r.rows[0]?.id) {
          return EmailTemplateService.get(Number(r.rows[0].id));
        }
        return null;
      })
      .catch(er => console.error(er));
    }

    result[key] = value.replace(/['"]/g, "");
  }

  return result;
};

export const getReportTemplate = component => {
  const entries = Object.entries(component);
  const variables: Binding[] = component?.templateEntity?.variables || [];
  // the fields only, one per line: never the card's type, which the report block doesn't have, nor its record, written
  // below (SST-264)
  const parsedString = entries
    .filter(e => !["id", "type", "record", "reportEntity"].includes(e[0]))
    .map(e => `${e[0]} ${variables.some(v => v.name === e[0] && v.type === "Object")
      ? e[1]
      : `"${e[1]}"`}`)
    .join("\n\t\t");

  return `\nfile = report {
    ${parsedString}
    record records
  }\n\n`;
};

export const getReportComponent = async (body: string): Promise<ScriptComponent> => {
  const result: ScriptComponent = {
    type: "Report",
    id: uniqid(),
  };

  if (!body) return result;

  const entries = getBodyEntries(body);

  for (const e of entries) {
    const key = e.match(/\w+/)[0];
    const value = e.replace(/\w+/, "").trim();
    if (!value) break;

    if (key === "keycode") {
      result.reportEntity = await EntityService.getPlainRecords("Report", "id", `keyCode is ${value}`)
        .then(r => {
          if (r.rows[0]?.id) {
            return PdfService.getReport((Number(r.rows[0].id)));
          }
          return null;
        })
        .catch(er => console.error(er));
    }
    result[key] = value.replace(/['"]/g, "");
  }

  return result;
};

export const importsRegexp = /import(\s+static)?\s+([\w]+)([.]?[\w*]+)+/g;
