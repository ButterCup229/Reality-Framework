/** Current authoring document only. No legacy conversion or runtime side effects. */
const RFProject = (() => {
  const VERSION = 4, CANVAS_SCHEMA = 1;
  const clone = value => JSON.parse(JSON.stringify(value));
  function requireCurrent(project) {
    if (!project || project.version !== VERSION || project.canvas?.schemaVersion !== CANVAS_SCHEMA)
      throw Error('此草稿不是当前创作室格式（v4），不自动转换或覆盖；请新建项目。');
    return project;
  }
  function seed(source) { return clone(requireCurrent(source)); }
  // Current v4 object subcards work by being mounted. The retired switch is
  // retained only for draft compatibility; effect.enabled is a separate action.
  function normalizeObjectSubcards(project) {
    requireCurrent(project);
    for (const board of project.canvas.boards)
      for (const node of board.nodes)
        if (node.type === 'function') node.enabled = true;
    return project;
  }
  function canvas(boards = [], boardId = boards[0]?.id ?? null) {
    return {version:1, schemaVersion:CANVAS_SCHEMA, boards, boardId, folders:[], folderAssignments:{}};
  }
  function source(domain, player = 'actor') { return domain === 'world' ? 'world' : domain === 'player' ? player : 'self'; }
  return {VERSION, CANVAS_SCHEMA, requireCurrent, seed, normalizeObjectSubcards, canvas, source};
})();
if (typeof module !== 'undefined' && module.exports) module.exports = RFProject;
