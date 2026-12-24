export function instanceGroup(instance) {
  // Artwork can also come from custom icons or a mod's menu assets.
  if (instance.modpack || instance.packSource || instance.packProject) return "整合包";
  return instance.loader === "vanilla" ? "原版" : "模组版本";
}

export function withPackArtwork(instances, artwork) {
  const byId = new Map(artwork.map((item) => [item.id, item]));
  return instances.map((item) => {
    if (item.packIcon || item.packLogo) return item;
    const source = byId.get(item.id);
    if (!source?.packIcon && !source?.packLogo) return item;
    return { ...item, packIcon: source.packIcon, packLogo: source.packLogo };
  });
}
