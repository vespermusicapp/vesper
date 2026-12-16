/** Vesper's declarative extension API v1. These types are for authors' build tools. */
export type Shelf = "recent" | "mixes" | "moods" | "collection" | "device";
export type Slot = "home" | "library";
export type Action = "home" | "search" | "library";
export type Component =
  | { type: "text"; text: string }
  | { type: "divider" }
  | { type: "button"; label: string; action: Action };
export interface Card {
  id: string;
  slot: Slot;
  title: string;
  components: Component[];
}
export interface Extension {
  apiVersion: 1;
  id: string;
  name: string;
  version: string;
  cards?: Card[];
  home?: { moveToTop?: Shelf[]; hide?: Shelf[] };
}
/** Run during authoring/build, never inside Vesper. Android validates the output again. */
export function toModule(spec: Extension): string {
  return "export default " + JSON.stringify(spec, null, 2) + ";\n";
}
