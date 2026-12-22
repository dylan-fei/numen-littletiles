-- One continuous 128-cube workspace. Only creates a reviewed draft, never places blocks.
-- Coordinates specify the minimum corner. Change them to suit the site.
local x,y,z = 0,0,0
local rules = {
    "gold_block@4=move(0,53,0,cylinder(.85,22)) || move(0,59,0,sphere(2.2)) || move(0,45,0,cylinder(4,5))",
    "gold_block@4=move(0,41,0,torus(8,.75)) || move(0,24,0,torus(19,1))",
    "gold_block@4=move(0,24,0,box(41,48,41) && y>=0 && shell(1,sphere(19.5)) && abs(sin(8*atan2(z,x)))<.19)",
    "warped_planks#48abb7@4=y>=24 && move(0,24,0,shell(1.2,sphere(19)))",
    "dark_prismarine#247688@2=move(0,24,0,cylinder(21,2)) || move(0,7,0,cylinder(24,2))",
    "quartz_block@2=move(0,15.5,0,radial(24,17.5,cylinder(.82,15)))",
    "blue_concrete#153454@2=move(0,15,0,cylinder(15,16))",
    "gold_block@2=move(0,9,0,torus(18,.6)) || move(0,22,0,torus(18,.6))",
    "smooth_quartz@2=move(0,4,0,cylinder(23,4)) || move(0,-23,0,cylinder(31,4))",
    "gold_block@2=move(0,1,0,cylinder(24,1)) || move(0,-20,0,cylinder(28,1))",
    "smooth_quartz@2=move(0,-10,0,radial(16,22,cylinder(1.4,23)))",
    "sandstone#ddae77@2=move(0,-10,0,cylinder(19,24))",
    "dark_prismarine#2b7480@2=move(0,-26,0,cylinder(33,2))",
    "smooth_quartz@2=move(0,-40,0,radial(16,28,cylinder(1.65,27)))",
    "dark_oak_planks#76382a@2=move(0,-40,0,cylinder(24,27))",
    "gold_block@2=move(0,-30,0,torus(28,1)) || move(0,-51,0,torus(28,1))",
    "quartz_block@2=move(0,-55,0,cylinder(37,4)) || move(0,-58,0,cylinder(42,2))",
    "sandstone#cda980@2=move(0,-60,0,cylinder(47,2)) || move(0,-62,0,cylinder(51,2))",
    "warped_planks#338591@2=move(0,-63.5,0,cylinder(61,1))"
}
-- Four satellite towers share the same local coordinate frame.
table.insert(rules,1,"gold_block@2=move(0,-10,0,radial(4,45,cylinder(.75,10)))")
table.insert(rules,2,"dark_prismarine#2e929d@2=y>=-20 && move(0,-20,0,radial(4,45,sphere(7)))")
table.insert(rules,3,"quartz_block@2=move(0,-21,0,radial(4,45,cylinder(8,2))) || move(0,-30,0,radial(4,45,cylinder(7,2)))")
table.insert(rules,4,"gold_block@2=move(0,-25,0,radial(4,45,cylinder(4.5,10)))")
table.insert(rules,5,"smooth_quartz@2=move(0,-45,0,radial(4,45,cylinder(5.5,30)))")
table.insert(rules,6,"sandstone#d8b58a@2=move(0,-61,0,radial(4,45,cylinder(8,5)))")
local draft = littletiles.workspace.stage(x,y,z,128,128,128,16,table.concat(rules,";"))
print(draft.id,draft.folder,draft.blocks,draft.boxes)
