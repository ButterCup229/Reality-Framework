"""Combine exported vanilla model layers with original default entity textures."""
import base64, json, pathlib, zipfile
root=pathlib.Path(__file__).resolve().parent.parent
layers=json.loads((root/'entity-models.json').read_text(encoding='utf-8'))
# Explicit mappings prevent similarly named skins being silently paired with wrong UV layouts.
entries={
 'allay':('Allay','allay/allay'), 'armadillo':('Armadillo','armadillo'),
 'axolotl':('Axolotl','axolotl/axolotl_lucy'), 'bat':('Bat','bat'), 'bee':('Bee','bee/bee'),
 'blaze':('Blaze','blaze'), 'camel':('Camel','camel/camel'), 'chicken':('Chicken','chicken'),
 'cod':('Cod','fish/cod'), 'cow':('Cow','cow/cow'), 'creeper':('Creeper','creeper/creeper'),
 'dolphin':('Dolphin','dolphin'), 'enderman':('Enderman','enderman/enderman'), 'endermite':('Endermite','endermite'),
 'fox':('Fox','fox/fox'), 'frog':('Frog','frog/temperate_frog'), 'ghast':('Ghast','ghast/ghast'),
 'glow_squid':('Squid','squid/glow_squid'), 'goat':('Goat','goat/goat'),
 'guardian':('Guardian','guardian'), 'elder_guardian':('Guardian','guardian_elder'),
 'hoglin':('Hoglin','hoglin/hoglin'), 'zoglin':('Hoglin','hoglin/zoglin'),
 'iron_golem':('IronGolem','iron_golem/iron_golem'), 'magma_cube':('LavaSlime','slime/magmacube'),
 'ocelot':('Ocelot','cat/ocelot'), 'cat':('Ocelot','cat/tabby'), 'panda':('Panda','panda/panda'),
 'phantom':('Phantom','phantom'), 'pig':('Pig','pig/pig'), 'polar_bear':('PolarBear','bear/polarbear'),
 'rabbit':('Rabbit','rabbit/brown'), 'ravager':('Ravager','illager/ravager'), 'salmon':('Salmon','fish/salmon'),
 'sheep':('Sheep','sheep/sheep'), 'shulker':('Shulker','shulker/shulker'), 'silverfish':('Silverfish','silverfish'),
 'slime':('Slime','slime/slime'), 'snow_golem':('SnowGolem','snow_golem'),
 'spider':('Spider','spider/spider'), 'cave_spider':('Spider','spider/cave_spider'), 'squid':('Squid','squid/squid'),
 'strider':('Strider','strider/strider'), 'turtle':('Turtle','turtle/big_sea_turtle'), 'vex':('Vex','illager/vex'),
 'villager':('Villager','villager/villager'), 'wandering_trader':('Villager','wandering_trader'),
 'warden':('Warden','warden/warden'), 'witch':('Witch','witch'), 'wither':('WitherBoss','wither/wither'),
 'wolf':('Wolf','wolf/wolf'), 'zombie':('Humanoid','zombie/zombie'), 'husk':('Humanoid','zombie/husk'),
 'drowned':('Drowned','zombie/drowned'), 'skeleton':('Skeleton','skeleton/skeleton'),
 'wither_skeleton':('Skeleton','skeleton/wither_skeleton'), 'stray':('Skeleton','skeleton/stray'),
 'piglin':('Piglin','piglin/piglin'), 'piglin_brute':('Piglin','piglin/piglin_brute'),
 'zombified_piglin':('Piglin','piglin/zombified_piglin'), 'llama':('Llama','llama/creamy'),
 'pillager':('Illager','illager/pillager'), 'vindicator':('Illager','illager/vindicator'),
 'evoker':('Illager','illager/evoker'), 'illusioner':('Illager','illager/illusioner'),
 'parrot':('Parrot','parrot/parrot_red_blue'), 'sniffer':('Sniffer','sniffer/sniffer'),
 'tadpole':('Tadpole','tadpole/tadpole'), 'zombie_villager':('ZombieVillager','zombie_villager/zombie_villager'),
}
extra={'sheep':[('SheepFur','sheep/sheep_fur',1)],'slime':[('SlimeOuter','slime/slime',.45)],'drowned':[('DrownedOuter','zombie/drowned_outer_layer',1)]}
result={'entities':{},'textures':{},'layers':{},'wardrobe':{}}
with zipfile.ZipFile(pathlib.Path.home()/'.gradle/caches/neoformruntime/artifacts/minecraft_1.21.1_client.jar') as archive:
 for name,(layer,texture) in entries.items():
  parts=[]
  for model,skin,opacity in [(layer,texture,1)]+extra.get(name,[]):
   if model not in layers:raise ValueError(f'Missing layer {model}')
   data=archive.read('assets/minecraft/textures/entity/'+skin+'.png')
   result['textures'][skin]='data:image/png;base64,'+base64.b64encode(data).decode('ascii')
   result['layers'][model]=layers[model]
   if model+'Baby' in layers:result['layers'][model+'Baby']=layers[model+'Baby']
   parts.append({'model':model,'texture':skin,'opacity':opacity})
  family='Piglin' if layer=='Piglin' else 'ZombieVillager' if layer=='ZombieVillager' else 'Humanoid' if layer in ['Humanoid','Skeleton','Drowned'] else None
  result['entities']['minecraft:'+name]={'parts':parts,'baby':layer+'Baby' in layers,'armorFamily':family,'villager':name in ['villager','zombie_villager']}
 for key,mesh in layers.items():
  if 'Armor_' in key:result['layers'][key]=mesh
 for name in archive.namelist():
  if name.endswith('.png') and (name.startswith('assets/minecraft/textures/models/armor/') or name.startswith(('assets/minecraft/textures/entity/villager/','assets/minecraft/textures/entity/zombie_villager/'))):
   key=name.removeprefix('assets/minecraft/textures/').removesuffix('.png')
   result['wardrobe'][key]='data:image/png;base64,'+base64.b64encode(archive.read(name)).decode('ascii')
(root/'entity-resources.json').write_text(json.dumps(result,ensure_ascii=False,separators=(',',':')),encoding='utf-8')
print('Bundled',len(entries),'vanilla entity previews')
