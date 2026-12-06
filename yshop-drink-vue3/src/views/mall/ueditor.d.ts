interface UEditorDialog {
  render(): void
  open(): void
}

interface UEditorUi {
  Dialog: new (options: {
    iframeUrl: string
    editor: unknown
    name: string
    title: string
    cssRules: string
  }) => UEditorDialog
  Button: new (options: {
    name: string
    title: string
    cssRules: string
    onclick: () => void
  }) => object
}

interface UEditorInstance {
  ui: UEditorUi
  registerUI(
    name: string,
    factory: (this: { dialog?: UEditorDialog }, editor: unknown, uiName: string) => object,
    index: number
  ): void
}

declare global {
  interface Window {
    UE: UEditorInstance
  }
}

export {}
