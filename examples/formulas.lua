-- Paste into Numen Lua. Replace the example world coordinates first.
local f = littletiles.formula
print(f.grids())
local x, y, z = 0, 80, 0
local sphere = "gold_block=r<0.2;glass=r<0.48"
local ring = "gold_block=abs(y)<0.035 && abs(sqrt(x^2+z^2)-0.33)<0.1;warped_planks=(sqrt(x^2+z^2)-0.33)^2+y^2<0.1^2"
local wave = "quartz_block=abs(y-0.28*sin(pi*x)*cos(pi*z))<0.08"
print(f.preview(x,y,z,1,1,1,16,sphere))
print(f.preview(x+2,y,z,1,1,1,32,ring))
print(f.preview(x+4,y,z,3,1,3,8,wave))
-- Uncomment one after checking the preview and the site.
-- print(f.build(x,y,z,1,1,1,16,sphere))
-- print(f.build(x+2,y,z,1,1,1,32,ring))
-- print(f.build(x+4,y,z,3,1,3,8,wave))
